package vn.vfl.crm.service.access;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.checkin.CheckInQuayViews;
import vn.vfl.crm.entity.access.AccessAttempt;
import vn.vfl.crm.entity.access.AccessVisit;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.membership.MembershipEntitlement;
import vn.vfl.crm.entity.membership.MembershipParticipant;
import vn.vfl.crm.entity.membership.UsageLedger;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.access.policy.AccessReasonCode;
import vn.vfl.crm.service.auth.AuthService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.customer.HoSoKhachService;
import vn.vfl.crm.service.lichpt.LichPtService;
import vn.vfl.crm.service.trial.TrialPassService;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Check-in tại quầy (đợt D — SRS v2.1 L06: CHK-01…07, CHK-10, PTB-06).
 *
 * <h2>Luồng</h2>
 * <pre>
 *  tìm khách (QR / mã / SĐT) ─► hồ sơ vào cửa: các quyền theo thứ tự CHK-02, mỗi quyền đạt / không đạt + mã
 *        └─► Vào cửa ─► đạt: lượt vào (+ trừ lượt BR-80, + lịch PT "Khách đã vào" PTB-06)
 *                     └► không đạt: lượt bị từ chối có mã (CHK-06) ─► Quản lý cho vào ngoại lệ (CHK-07)
 * </pre>
 *
 * <h2>Thứ tự kiểm một quyền</h2>
 * CHK-02 (còn hạn, đã kích hoạt, còn lượt) → CHK-03 (đúng CLB) → CHK-04 (tạm khoá, nợ quá hạn qua 7 ngày
 * ân hạn). Hồ sơ khách bị chặn ({@code ACCESS_RESTRICTED}) chặn mọi quyền. Khi không quyền nào đạt, mã
 * trả về là mã của quyền "đi xa nhất" trong chuỗi kiểm — gói đang tạm khoá nói nhiều hơn gói cũ đã hết hạn.
 *
 * <h2>Khác {@link CheckInService}</h2>
 * {@code CheckInService} (BE-11) nhận một mã đã quét và chọn gói theo chính sách P08 cấu hình trong
 * tenant. Màn quầy làm theo luật SRS đã chốt (BR-79…83) và ghi được cả lượt bằng vé trải nghiệm, lịch PT,
 * ngoại lệ — những lượt không có quyền lợi gói để gắn (V40).
 *
 * <h2>Chưa làm</h2>
 * Khách đi kèm (CHK-09, đợt 1b), nhập bù khi mất mạng (CHK-11), check-out. Ngoại lệ là một bước: Quản lý
 * CLB thao tác ngay tại quầy (chưa có hàng chờ "lễ tân đề nghị — quản lý duyệt từ máy khác").
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CheckInQuayService {

    static final String QUYEN_VAO = MaQuyenSrs.CHECKIN_PERFORM;
    static final String QUYEN_NGOAI_LE = MaQuyenSrs.CHECKIN_OVERRIDE;
    /** Quản lý trở lên cho vào ngoại lệ được cả khi DB chưa chạy script cấp CHECKIN_OVERRIDE. */
    static final Set<String> VAI_TRO_NGOAI_LE = Set.of("ADMIN", "DIRECTOR", "MANAGER");
    /** CHK-07: số lần nhập sai tài khoản quản lý cho phép trong {@link #KHOA_NHAP_SAI}, tính theo tài khoản. */
    public static final int NHAP_SAI_TOI_DA = 5;
    static final Duration KHOA_NHAP_SAI = Duration.ofMinutes(15);
    private static final String KHOA_REDIS_NHAP_SAI = "checkin-override:sai:";

    /** CHK-05 / RV-T13: quét lại trong khoảng này không tạo lượt mới. */
    static final Duration CHONG_TRUNG = Duration.ofMinutes(30);
    /** CHK-04 / PAY-16: kỳ quá hạn chặn vào cửa sau 7 ngày ân hạn. */
    static final int AN_HAN_NO_NGAY = 7;
    /** CHK-07: lượt ngoại lệ phải đi sau một lượt bị từ chối gần đây. */
    static final Duration NGOAI_LE_SAU_TU_CHOI = Duration.ofHours(2);
    /** Gói / vé đã hết hạn quá lâu thì không đưa lên màn quầy nữa. */
    static final int HIEN_HET_HAN_NGAY = 90;

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final PermissionEvaluator permissionEvaluator;
    private final TrialPassService trialPassService;
    private final LichPtService lichPtService;
    private final AuditService auditService;
    private final AuthService authService;
    private final StringRedisTemplate redis;

    /* ════════════════════════ CHK-01 — Nhận diện khách ════════════════════════ */

    /**
     * Tìm khách theo mã QR / mã khách / mã hội viên / mã gói / mã vé / SĐT (và tên, khi gõ tay).
     * Mã khớp đúng thì chỉ trả người đó; SĐT ra nhiều người thì lễ tân chọn.
     *
     * @param quet chuỗi đến từ camera / đầu đọc: không tìm theo tên, và không ra ai thì ghi một lượt bị
     *             từ chối {@code CUSTOMER_NOT_FOUND} (một lần quét hỏng là một lần khách đứng ở cửa)
     */
    @Transactional
    public CheckInQuayViews.KetQuaTim tim(String q, Long locationId, boolean quet) {
        Nguoi n = nguoi(locationId);
        String tu = LeadFlow.trimToNull(q);
        if (tu == null) return new CheckInQuayViews.KetQuaTim(List.of(), null);

        Map<Long, String> thay = new LinkedHashMap<>();
        // 1. Mã vào cửa đã cấp (access_tokens): so bằng băm, không bao giờ so chuỗi gốc.
        for (Object id : em.createNativeQuery("""
                        select p.customer_id from access_tokens k
                          join membership_participants p on p.tenant_id = k.tenant_id and p.id = k.participant_id
                         where k.tenant_id = :t and k.token_hash = :h and k.revoked_at is null
                           and (k.expires_at is null or k.expires_at > now()) and p.customer_id is not null
                        """)
                .setParameter("t", n.tenantId).setParameter("h", AccessTokenService.hashToken(tu)).getResultList()) {
            thay.putIfAbsent(((Number) id).longValue(), "qr");
        }
        // 2. Mã khách / hội viên / gói / vé — khớp đúng, không phân biệt hoa thường.
        if (thay.isEmpty()) {
            for (Object id : em.createNativeQuery("""
                            select c.id from customers c where c.tenant_id = :t and upper(c.customer_code) = :ma
                            union select m.customer_id from members m where m.tenant_id = :t and upper(m.member_code) = :ma
                            union select p.customer_id from memberships ms
                              join membership_participants p on p.tenant_id = ms.tenant_id and p.membership_id = ms.id
                             where ms.tenant_id = :t and upper(ms.membership_no) = :ma and p.customer_id is not null
                               and (p.valid_until is null or p.valid_until > now())
                            union select tp.customer_id from trial_passes tp where tp.tenant_id = :t and upper(tp.code) = :ma
                            """)
                    .setParameter("t", n.tenantId).setParameter("ma", tu.toUpperCase()).getResultList()) {
                thay.putIfAbsent(((Number) id).longValue(), quet ? "qr" : "ma");
            }
        }
        // 3. SĐT (từ 4 chữ số), rồi tên — chỉ khi gõ tay.
        if (thay.isEmpty()) {
            String sdt = LeadFlow.chuanHoaSdt(tu);
            if (sdt != null && sdt.startsWith("+84")) sdt = "0" + sdt.substring(3);
            boolean theoSo = sdt != null && sdt.matches("\\d{4,}");
            if (theoSo) {
                for (Object id : em.createNativeQuery("""
                                select c.id from customers c where c.tenant_id = :t and c.phone like :sdt
                                 order by (c.phone = :dung) desc, c.archived_at nulls first, c.id desc limit 20
                                """)
                        .setParameter("t", n.tenantId).setParameter("sdt", "%" + sdt + "%").setParameter("dung", sdt)
                        .getResultList()) {
                    thay.putIfAbsent(((Number) id).longValue(), "sdt");
                }
            } else if (!quet && tu.length() >= 2) {
                for (Object id : em.createNativeQuery("""
                                select c.id from customers c where c.tenant_id = :t and vfl_fold(c.full_name) like vfl_fold(:ten)
                                 order by c.archived_at nulls first, c.id desc limit 20
                                """)
                        .setParameter("t", n.tenantId).setParameter("ten", "%" + tu.toLowerCase() + "%")
                        .getResultList()) {
                    thay.putIfAbsent(((Number) id).longValue(), "ten");
                }
            }
        }

        if (thay.isEmpty()) {
            if (quet) {
                ghiTuChoi(n, null, null, null, AccessReasonCode.CUSTOMER_NOT_FOUND,
                        "Mã quét không khớp hồ sơ khách nào", OffsetDateTime.now());
            }
            return new CheckInQuayViews.KetQuaTim(List.of(), AccessReasonCode.CUSTOMER_NOT_FOUND);
        }
        List<CheckInQuayViews.KhachTim> ra = new ArrayList<>();
        for (Map.Entry<Long, String> e : thay.entrySet()) {
            Khach k = khach(n.tenantId, e.getKey());
            if (k == null) continue;
            ra.add(new CheckInQuayViews.KhachTim(String.valueOf(k.id), k.ma, k.ten, HoSoKhachService.cheSdt(k.sdt),
                    k.namSinh, k.anh, e.getValue(), k.biChan()));
        }
        return new CheckInQuayViews.KetQuaTim(ra, ra.isEmpty() ? AccessReasonCode.CUSTOMER_NOT_FOUND : null);
    }

    /* ════════════════════════ Hồ sơ vào cửa (CHK-02/03/04) ════════════════════════ */

    @Transactional(readOnly = true)
    public CheckInQuayViews.HoSo hoSo(Long khachId, Long locationId) {
        Nguoi n = nguoi(locationId);
        Khach k = khach(n.tenantId, khachId);
        if (k == null) throw khongThayKhach();
        OffsetDateTime now = OffsetDateTime.now();
        DanhGia dg = danhGia(n, k, now);
        return new CheckInQuayViews.HoSo(String.valueOf(k.id), k.ma, k.maHoiVien, k.ten,
                HoSoKhachService.cheSdt(k.sdt), k.namSinh, k.anh, k.biChan(), goi(n, k.id, now),
                dg.ungVien.stream().map(u -> u.view(n.zone)).toList(),
                dg.chon == null ? null : dg.chon.khoa, dg.maLyDo, dg.lyDo,
                vuaVao(n, k.id, now), luot(n, " and x.customer_id = :kh", Map.of("kh", k.id), 20));
    }

    /* ════════════════════════ CHK-05 / CHK-06 — Vào cửa ════════════════════════ */

    @Transactional
    public CheckInQuayViews.KetQua vaoCua(CheckInQuayViews.VaoCua in) {
        Nguoi n = nguoi(id(in.locationId(), "locationId", "Chọn CLB."));
        long khachId = id(in.khachId(), "khachId", "Chọn khách.");
        khoaKhach(n.tenantId, khachId);
        String key = LeadFlow.trimToNull(in.idempotencyKey());

        // Bấm lại cùng một lần: trả đúng lượt đã tạo.
        if (key != null) {
            Long cu = motSo(em.createNativeQuery(
                            "select id from access_visits where tenant_id = :t and idempotency_key = :k")
                    .setParameter("t", n.tenantId).setParameter("k", key));
            if (cu != null) {
                CheckInQuayViews.Luot l = motLuot(n, cu);
                return new CheckInQuayViews.KetQua("cho-vao", null, null, l, l.quyen(), l.truLuot(), null, null, null);
            }
        }

        OffsetDateTime now = OffsetDateTime.now();
        CheckInQuayViews.KetQua trung = trung(n, khachId, now);
        if (trung != null) return trung;

        Khach k = khach(n.tenantId, khachId);
        DanhGia dg = danhGia(n, k, now);
        UngVien chon = dg.chon;
        if (LeadFlow.trimToNull(in.quyen()) != null) {
            chon = dg.ungVien.stream().filter(u -> u.khoa.equals(in.quyen().trim())).findFirst()
                    .orElseThrow(() -> ProblemException.field(400, "Quyền vào cửa không thuộc khách này.", "quyen",
                            "Chọn lại quyền vào cửa."));
        }
        if (chon == null || !chon.hopLe()) {
            String ma = chon != null ? chon.maLyDo : dg.maLyDo;
            String ly = chon != null ? chon.lyDo : dg.lyDo;
            AccessAttempt a = ghiTuChoi(n, khachId, chon != null ? chon.participantId : null,
                    chon != null ? chon.trialPassId : null, ma, ly, now);
            return new CheckInQuayViews.KetQua("tu-choi", ma, ly, luotTuChoi(n, a.getId()),
                    chon != null ? chon.ma : null, 0, null, null, null);
        }

        // ── Đạt: ghi lượt ──
        int tru = 0;
        Integer conLai = chon.conLai;
        AccessVisit.AccessVisitBuilder v = AccessVisit.builder();
        switch (chon.loai) {
            case "goi-thoi-han", "goi-luot" -> {
                v.visitKind("package")
                        .participant(em.getReference(MembershipParticipant.class, chon.participantId))
                        .entitlement(em.getReference(MembershipEntitlement.class, chon.entitlementId));
                if (chon.truLuot) tru = chon.moiLan;
            }
            case "ve-trai-nghiem" -> {
                v.visitKind("trial").trialPassId(chon.trialPassId);
                // Vé đã dùng hết nhưng hôm nay đã vào ở CLB này: vào lại không trừ, không ghi lần dùng (BR-80).
                if (!chon.vaoLaiVeDaHet) {
                    tru = trialPassService.dungVaoCuaTaiQuay(chon.trialPassId, n.branchId);
                    if (conLai != null) conLai = conLai - tru;
                }
            }
            case "lich-pt" -> {
                v.visitKind("pt_booking").bookingId(chon.bookingId);
                if (chon.participantId != null) v.participant(em.getReference(MembershipParticipant.class, chon.participantId));
                if (chon.entitlementId != null) v.entitlement(em.getReference(MembershipEntitlement.class, chon.entitlementId));
            }
            default -> throw new IllegalStateException("Loại quyền lạ: " + chon.loai);
        }
        AccessVisit visit = ghiLuot(n, khachId, v, tru, key, now);
        if ("package".equals(visit.getVisitKind()) && tru > 0) {
            // ck_usage_ledger_3: dòng 'consume' có delta âm.
            em.persist(UsageLedger.builder()
                    .tenant(em.getReference(Tenant.class, n.tenantId))
                    .entitlement(em.getReference(MembershipEntitlement.class, chon.entitlementId))
                    .entryType("consume")
                    .deltaUnits(-tru)
                    .accessVisitId(visit.getId())
                    .occurredAt(now)
                    .createdBy(em.getReference(User.class, n.userId))
                    .reason("Vào cửa tại " + n.tenClb)
                    .idempotencyKey("visit-consume:" + visit.getId())
                    .build());
            if (conLai != null) conLai = conLai - tru;
        }
        String lich = checkInLichPt(n, visit, chon.bookingId, now);
        ghiDat(n, khachId, visit, now, null);
        CheckInQuayViews.Luot l = motLuot(n, visit.getId());
        return new CheckInQuayViews.KetQua("cho-vao", null, null, l, chon.ma, tru, conLai, lich, chon.canhBao);
    }

    /* ════════════════════════ CHK-07 — Cho vào ngoại lệ ════════════════════════ */

    /**
     * Lễ tân (phiên đang đăng nhập, cần CHECKIN_PERFORM) đề nghị; Quản lý CLB duyệt ngay trên màn đó bằng
     * tài khoản + mật khẩu của mình. Phiên lễ tân không đổi; quyền CHECKIN_OVERRIDE kiểm trên tài khoản
     * quản lý, tại CLB này (BR-82: lễ tân không tự cho vào ngoại lệ — AC-053).
     *
     * <p>Sai tài khoản / mật khẩu / thiếu quyền đều là {@code PERMISSION_DENIED}, không nói rõ cái nào sai.
     * Sai quá {@value #NHAP_SAI_TOI_DA} lần cho một tài khoản trong 15 phút thì khoá nhập ({@code TOO_MANY_ATTEMPTS}).
     */
    @Transactional
    public CheckInQuayViews.KetQua ngoaiLe(CheckInQuayViews.NgoaiLe in) {
        Nguoi n = nguoi(id(in.locationId(), "locationId", "Chọn CLB."));
        String lyDo = LeadFlow.trimToNull(in.lyDo());
        if (lyDo == null) {
            throw new ProblemException(400, "Nhập lý do cho vào ngoại lệ.",
                    Map.of("lyDo", List.of("Nhập lý do cho vào ngoại lệ.")), "REASON_REQUIRED");
        }
        String quanLy = LeadFlow.trimToNull(in.quanLy());
        if (quanLy == null || in.matKhau() == null || in.matKhau().isEmpty()) {
            throw new ProblemException(400, "Quản lý CLB nhập tài khoản và mật khẩu để duyệt.",
                    Map.of("quanLy", List.of("Nhập tài khoản và mật khẩu quản lý.")), "APPROVER_REQUIRED");
        }
        long khachId = id(in.khachId(), "khachId", "Chọn khách.");
        khoaKhach(n.tenantId, khachId);
        OffsetDateTime now = OffsetDateTime.now();

        // Điều kiện trước: một lượt bị từ chối vừa xảy ra, của đúng khách, tại đúng CLB.
        Long tuChoiId = LeadFlow.trimToNull(in.luotTuChoiId()) == null ? null
                : id(in.luotTuChoiId(), "luotTuChoiId", "Lượt bị từ chối không hợp lệ.");
        Long tuChoi = motSo(em.createNativeQuery("""
                        select a.id from access_attempts a
                         where a.tenant_id = :t and a.customer_id = :kh and a.branch_id = :b and a.result = 'denied'
                           and a.attempted_at > :tu and (:a = 0 or a.id = :a)
                         order by a.attempted_at desc limit 1
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("b", n.branchId)
                .setParameter("tu", now.minus(NGOAI_LE_SAU_TU_CHOI)).setParameter("a", tuChoiId == null ? 0L : tuChoiId));
        if (tuChoi == null) {
            throw new ProblemException(409, "Chỉ cho vào ngoại lệ ngay sau khi khách bị từ chối tại CLB này.",
                    null, "NO_RECENT_DENIAL");
        }
        TenantUserPrincipal duyet = quanLyDuyet(n, quanLy, in.matKhau());
        Long daMo = motSo(em.createNativeQuery(
                        "select id from access_visits where tenant_id = :t and denied_attempt_id = :a")
                .setParameter("t", n.tenantId).setParameter("a", tuChoi));
        if (daMo != null) {
            CheckInQuayViews.Luot l = motLuot(n, daMo);
            return new CheckInQuayViews.KetQua("cho-vao", null, null, l, null, 0, null, null, null);
        }
        CheckInQuayViews.KetQua trung = trung(n, khachId, now);
        if (trung != null) return trung;

        String maTuChoi = (String) em.createNativeQuery("select reason_code from access_attempts where id = :a")
                .setParameter("a", tuChoi).getSingleResult();
        AccessVisit visit = ghiLuot(n, khachId, AccessVisit.builder()
                .visitKind("exception")
                .overrideReason(lyDo)
                .overrideBy(em.getReference(User.class, duyet.getUserId()))
                .deniedAttemptId(tuChoi), 0, null, now);
        String lich = checkInLichPt(n, visit, null, now);
        ghiDat(n, khachId, visit, now, "Ngoại lệ sau " + maTuChoi + ": " + lyDo);
        // Người thực hiện của dòng audit là lễ tân (phiên); người duyệt ghi trong nội dung.
        auditService.log("AccessVisit", visit.getId(), "CHECKIN_OVERRIDE", maTuChoi,
                Map.of("customer", khachId, "reason", lyDo, "deniedAttempt", tuChoi,
                        "deNghiBoi", n.userId, "duyetBoi", duyet.getUserId(), "duyetBoiLogin", duyet.getLogin()),
                n.branchId);
        return new CheckInQuayViews.KetQua("cho-vao", null, null, motLuot(n, visit.getId()), null, 0, null, lich, null);
    }

    /* ════════════════════════ Lượt trong ngày tại CLB ════════════════════════ */

    /**
     * Lượt vào và lượt bị từ chối tại CLB trong một ngày (giờ CLB), mới nhất trước.
     *
     * @param chi {@code vao}, {@code tu-choi}, {@code ngoai-le}; trống = tất cả
     */
    @Transactional(readOnly = true)
    public CheckInQuayViews.TrangLuot luotTrongNgay(Long locationId, String ngay, String chi, Integer page,
                                                     Integer pageSize) {
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        Nguoi n = nguoi(locationId);
        LocalDate d;
        try {
            d = LeadFlow.trimToNull(ngay) == null ? LocalDate.now(n.zone) : LocalDate.parse(ngay.trim());
        } catch (RuntimeException e) {
            throw ProblemException.field(400, "Ngày không hợp lệ.", "ngay", "Dạng YYYY-MM-DD.");
        }
        String loc = switch (chi == null ? "" : chi) {
            case "vao" -> " and x.loai = 'vao'";
            case "tu-choi" -> " and x.loai = 'tu-choi'";
            case "ngoai-le" -> " and x.kieu = 'exception'";
            default -> "";
        };
        String ngayDk = " and x.branch_id = :b and x.luc >= :tu and x.luc < :den";
        Map<String, Object> ts = Map.of("b", n.branchId, "tu", d.atStartOfDay(n.zone).toOffsetDateTime(),
                "den", d.plusDays(1).atStartOfDay(n.zone).toOffsetDateTime());
        long total = demLuot(n, ngayDk + loc, ts);
        List<CheckInQuayViews.Luot> items = luot(n, ngayDk + loc, ts, co, Paged.boQua(trang, co));
        return new CheckInQuayViews.TrangLuot(items, trang, co, total, Paged.soTrang(total, co),
                demLuot(n, ngayDk + " and x.loai = 'vao'", ts), demLuot(n, ngayDk + " and x.loai = 'tu-choi'", ts));
    }

    /* ════════════════════════ Đánh giá quyền ════════════════════════ */

    /** Một quyền vào cửa ứng viên và kết quả kiểm của nó. */
    private static final class UngVien {
        String khoa;
        String loai;
        /** Thứ tự CHK-02: 1 gói thời hạn, 2 gói lượt, 3 vé trải nghiệm, 4 lịch PT. */
        int nhom;
        String ten;
        String ma;
        String clb;
        OffsetDateTime hetHan;
        OffsetDateTime batDau;
        OffsetDateTime ketThuc;
        Integer conLai;
        boolean truLuot;
        int moiLan = 1;
        boolean vaoLaiVeDaHet;
        String maLyDo;
        String lyDo;
        Long entitlementId;
        Long participantId;
        Long trialPassId;
        Long bookingId;
        Long orderId;
        /** 03/11 — cảnh báo không chặn (đơn có kỳ trả góp quá hạn): vẫn vào được, lễ tân thấy để nhắc khách. */
        String canhBao;

        boolean hopLe() {
            return maLyDo == null;
        }

        void khong(String ma, String ly) {
            if (maLyDo == null) {
                maLyDo = ma;
                lyDo = ly;
            }
        }

        CheckInQuayViews.Quyen view(ZoneId zone) {
            return new CheckInQuayViews.Quyen(khoa, loai, ten, ma, iso(hetHan), conLai, hopLe() && truLuot, hopLe(),
                    maLyDo, lyDo, clb, iso(batDau), iso(ketThuc), canhBao);
        }
    }

    private record DanhGia(List<UngVien> ungVien, UngVien chon, String maLyDo, String lyDo) {
    }

    /**
     * Mọi quyền vào cửa của khách tại CLB, đã kiểm và xếp: quyền đạt trước, trong mỗi nhóm theo thứ tự
     * CHK-02 (không tính lượt trước để không trừ lượt oan — BR-79), gói lượt hết hạn sớm trước.
     */
    private DanhGia danhGia(Nguoi n, Khach k, OffsetDateTime now) {
        List<UngVien> ds = new ArrayList<>();
        ds.addAll(ungVienGoi(n, k.id, now));
        ds.addAll(ungVienVe(n, k.id, now));
        ds.addAll(ungVienLich(n, k.id, now));
        if (k.biChan()) {
            for (UngVien u : ds) {
                u.maLyDo = AccessReasonCode.ACCESS_RESTRICTED;
                u.lyDo = "Hồ sơ khách đang bị chặn vào cửa";
            }
        }
        ds.sort(Comparator.comparing((UngVien u) -> !u.hopLe()).thenComparingInt(u -> u.nhom)
                .thenComparing(u -> u.hetHan, Comparator.nullsLast(Comparator.naturalOrder())));
        UngVien chon = ds.stream().filter(UngVien::hopLe).findFirst().orElse(null);
        if (chon != null) return new DanhGia(ds, chon, null, null);
        if (k.biChan()) {
            return new DanhGia(ds, null, AccessReasonCode.ACCESS_RESTRICTED, "Hồ sơ khách đang bị chặn vào cửa");
        }
        UngVien nangNhat = ds.stream().max(Comparator.comparingInt((UngVien u) -> bac(u.maLyDo))
                .thenComparing(u -> -u.nhom)).orElse(null);
        return nangNhat == null
                ? new DanhGia(ds, null, AccessReasonCode.NO_VALID_ENTITLEMENT, "Khách không có gói, vé hay lịch PT nào")
                : new DanhGia(ds, null, nangNhat.maLyDo, nangNhat.lyDo);
    }

    /** Mã nào "đi xa" hơn trong chuỗi CHK-02 → 03 → 04. */
    private static int bac(String ma) {
        if (ma == null) return 0;
        return switch (ma) {
            case AccessReasonCode.PACKAGE_FROZEN, AccessReasonCode.PAYMENT_OVERDUE -> 4;
            case AccessReasonCode.WRONG_CLUB, AccessReasonCode.NO_BOOKING_IN_WINDOW -> 3;
            case AccessReasonCode.PACKAGE_NOT_ACTIVATED -> 2;
            default -> 1;
        };
    }

    /** (1)(2) Gói hội viên mà khách là người sử dụng, quyền lợi vào cửa (usage_kind = access). */
    private List<UngVien> ungVienGoi(Nguoi n, long khachId, OffsetDateTime now) {
        List<UngVien> ra = new ArrayList<>();
        boolean daTruHomNay = daTruHomNay(n, khachId, now);
        for (Object row : em.createNativeQuery("""
                        select e.id, p.id as participant_id, m.membership_no, m.status, m.valid_from, m.valid_until,
                               e.is_unlimited, coalesce(e.units_per_use, 1), coalesce(pr.name, oi.description_snapshot),
                               o.id as order_id,
                               exists (select 1 from membership_branch_access a where a.tenant_id = m.tenant_id
                                         and a.membership_id = m.id and a.branch_id = :b) as dung_clb,
                               exists (select 1 from membership_freezes f where f.tenant_id = m.tenant_id
                                         and f.membership_id = m.id and f.status = 'approved'
                                         and f.starts_at <= :now and f.ends_at > :now) as dang_khoa,
                               (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                 where u.tenant_id = e.tenant_id and u.entitlement_id = e.id) as so_du,
                               m.activation_block_code
                          from membership_participants p
                          join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                          join membership_entitlements e on e.tenant_id = m.tenant_id and e.membership_id = m.id
                               and e.usage_kind = 'access' and (e.participant_id is null or e.participant_id = p.id)
                          join order_items oi on oi.id = m.order_item_id
                          join orders o on o.id = oi.order_id
                          left join product_versions pv on pv.id = oi.product_version_id
                          left join products pr on pr.id = pv.product_id
                         where p.tenant_id = :t and p.customer_id = :kh
                           and (p.valid_until is null or p.valid_until > :now)
                           and m.status <> 'cancelled'
                           and (m.valid_until is null or m.valid_until > :han)
                         order by m.valid_until nulls last, e.id
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("b", n.branchId)
                .setParameter("now", now).setParameter("han", now.minusDays(HIEN_HET_HAN_NGAY))
                .getResultList()) {
            Object[] r = (Object[]) row;
            UngVien u = new UngVien();
            u.entitlementId = lng(r[0]);
            u.khoa = "goi:" + u.entitlementId;
            u.participantId = lng(r[1]);
            u.ma = (String) r[2];
            String trangThai = (String) r[3];
            OffsetDateTime tu = odt(r[4]);
            u.hetHan = odt(r[5]);
            boolean khongGioiHan = Boolean.TRUE.equals(r[6]);
            u.moiLan = ((Number) r[7]).intValue();
            u.ten = (String) r[8];
            u.orderId = lng(r[9]);
            u.loai = khongGioiHan ? "goi-thoi-han" : "goi-luot";
            u.nhom = khongGioiHan ? 1 : 2;
            int soDu = ((Number) r[12]).intValue();
            u.conLai = khongGioiHan ? null : soDu;
            u.truLuot = !khongGioiHan && !daTruHomNay;

            // CHK-02: đã kích hoạt, còn hạn, còn lượt.
            boolean choDuyetNgay = "pending".equals(trangThai)
                    && vn.vfl.crm.service.membership.eligibility.ConditionCode.START_DATE_APPROVAL.equals(r[13]);
            if (choDuyetNgay) {
                u.khong(AccessReasonCode.PACKAGE_NOT_ACTIVATED, "Gói chờ Giám đốc duyệt ngày bắt đầu");
            } else if ("pending".equals(trangThai)) {
                u.khong(AccessReasonCode.PACKAGE_NOT_ACTIVATED, "Gói chưa kích hoạt");
            } else if ("scheduled".equals(trangThai) || (tu != null && now.isBefore(tu))) {
                u.khong(AccessReasonCode.PACKAGE_NOT_ACTIVATED, "Gói chưa đến ngày hiệu lực");
            } else if ("expired".equals(trangThai) || (u.hetHan != null && !now.isBefore(u.hetHan))) {
                u.khong(AccessReasonCode.PACKAGE_EXPIRED, "Gói đã hết hạn");
            } else if ("exhausted".equals(trangThai) || (u.truLuot && soDu < u.moiLan)) {
                u.khong(AccessReasonCode.NO_VALID_ENTITLEMENT, "Gói đã hết lượt");
            }
            // CHK-03
            if (!Boolean.TRUE.equals(r[10])) u.khong(AccessReasonCode.WRONG_CLUB, "Gói không dùng được tại " + n.tenClb);
            // CHK-04
            if ("frozen".equals(trangThai) || Boolean.TRUE.equals(r[11])) {
                u.khong(AccessReasonCode.PACKAGE_FROZEN, "Gói đang tạm khoá (bảo lưu)");
            }
            /* 03/11 (chủ repo): kỳ trả góp quá hạn CHỈ CẢNH BÁO, không chặn vào cửa. */
            if (u.hopLe() && noQuaHan(n.tenantId, u.orderId, now)) {
                u.canhBao = "Khách có kỳ trả góp quá hạn — nhắc khách thanh toán.";
            }
            u.clb = n.tenClb;
            ra.add(u);
        }
        return ra;
    }

    /** (3) Vé trải nghiệm MBS. Vé PT / lớp dùng cho buổi thử có lịch — đi qua (4). */
    private List<UngVien> ungVienVe(Nguoi n, long khachId, OffsetDateTime now) {
        List<UngVien> ra = new ArrayList<>();
        OffsetDateTime dauNgay = dauNgay(n, now);
        for (Object row : em.createNativeQuery("""
                        select t.id, t.code, p.name, t.status, t.mode, t.units_total, t.units_used, t.valid_to,
                               (t.branch_id = :b or exists (select 1 from plan_branch_access a
                                  where a.product_version_id = t.product_version_id and a.branch_id = :b)) as dung_clb,
                               exists (select 1 from trial_pass_uses u where u.tenant_id = t.tenant_id
                                         and u.trial_pass_id = t.id and u.branch_id = :b and u.use_kind = 'checkin'
                                         and u.used_at >= :dau) as vao_hom_nay
                          from trial_passes t join products p on p.id = t.product_id
                         where t.tenant_id = :t and t.customer_id = :kh and t.service = 'mbs' and t.status <> 'cancelled'
                           and (t.valid_to is null or t.valid_to > :han)
                         order by t.valid_to nulls last, t.id
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("b", n.branchId)
                .setParameter("dau", dauNgay).setParameter("han", now.minusDays(HIEN_HET_HAN_NGAY))
                .getResultList()) {
            Object[] r = (Object[]) row;
            UngVien u = new UngVien();
            u.trialPassId = lng(r[0]);
            u.khoa = "ve:" + u.trialPassId;
            u.loai = "ve-trai-nghiem";
            u.nhom = 3;
            u.ma = (String) r[1];
            u.ten = (String) r[2];
            String trangThai = (String) r[3];
            boolean theoBuoi = "sessions".equals(r[4]);
            u.hetHan = odt(r[7]);
            u.conLai = theoBuoi ? Math.max(0, ((Number) r[5]).intValue() - ((Number) r[6]).intValue()) : null;
            boolean vaoHomNay = Boolean.TRUE.equals(r[9]);
            u.truLuot = theoBuoi && !vaoHomNay;
            boolean hetHanThoiGian = u.hetHan != null && !now.isBefore(u.hetHan);

            if ("pending_payment".equals(trangThai)) {
                u.khong(AccessReasonCode.PACKAGE_NOT_ACTIVATED, "Vé có phí chưa thu đủ tiền");
            } else if ("expired".equals(trangThai) || hetHanThoiGian) {
                u.khong(AccessReasonCode.PACKAGE_EXPIRED, "Vé đã hết hạn");
            } else if ("used_up".equals(trangThai)) {
                if (vaoHomNay) {
                    u.vaoLaiVeDaHet = true; // BR-80: vào lại trong ngày không trừ thêm
                } else {
                    u.khong(AccessReasonCode.PACKAGE_EXPIRED, "Vé đã dùng hết số buổi");
                }
            }
            if (!Boolean.TRUE.equals(r[8])) u.khong(AccessReasonCode.WRONG_CLUB, "Vé không dùng được tại " + n.tenClb);
            u.clb = n.tenClb;
            ra.add(u);
        }
        return ra;
    }

    /**
     * (4) Lịch PT / buổi thử đã xác nhận hôm nay (CHK-10): vào được từ lúc mở check-in của buổi (mặc định
     * 30 phút trước giờ bắt đầu, theo luật Lịch PT của CLB) tới hết giờ kết thúc. Vẫn áp CHK-04 lên gói PT.
     */
    private List<UngVien> ungVienLich(Nguoi n, long khachId, OffsetDateTime now) {
        List<UngVien> ra = new ArrayList<>();
        OffsetDateTime dau = dauNgay(n, now);
        for (Object row : em.createNativeQuery("""
                        select b.id, b.status, s.branch_id, br.name, s.starts_at, s.ends_at, s.session_kind, s.name,
                               b.entitlement_id, b.participant_id, m.membership_no, m.status, o.id,
                               exists (select 1 from membership_freezes f where f.tenant_id = m.tenant_id
                                         and f.membership_id = m.id and f.status = 'approved'
                                         and f.starts_at <= :now and f.ends_at > :now) as dang_khoa,
                               b.is_trial
                          from bookings b
                          join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                          join branches br on br.id = s.branch_id
                          left join membership_entitlements e on e.id = b.entitlement_id
                          left join memberships m on m.id = e.membership_id
                          left join order_items oi on oi.id = m.order_item_id
                          left join orders o on o.id = oi.order_id
                         where b.tenant_id = :t and b.customer_id = :kh
                           and b.status in ('pending', 'confirmed', 'checked_in') and s.status <> 'cancelled'
                           and s.session_kind in ('pt', 'trial')
                           and s.starts_at < :den and s.ends_at > :dau
                         order by s.starts_at
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("now", now)
                .setParameter("dau", dau).setParameter("den", dau.plusDays(1))
                .getResultList()) {
            Object[] r = (Object[]) row;
            UngVien u = new UngVien();
            u.bookingId = lng(r[0]);
            u.khoa = "lich:" + u.bookingId;
            u.loai = "lich-pt";
            u.nhom = 4;
            String trangThai = (String) r[1];
            long clb = lng(r[2]);
            u.clb = (String) r[3];
            u.batDau = odt(r[4]);
            u.ketThuc = odt(r[5]);
            u.hetHan = u.ketThuc;
            u.ten = "trial".equals(r[6]) || Boolean.TRUE.equals(r[14]) ? "Buổi thử " + r[7] : (String) r[7];
            u.entitlementId = r[8] == null ? null : lng(r[8]);
            u.participantId = r[9] == null ? null : lng(r[9]);
            u.ma = (String) r[10];
            String trangThaiGoi = (String) r[11];
            u.orderId = r[12] == null ? null : lng(r[12]);
            u.truLuot = false; // buổi có người hướng dẫn trừ theo buổi (PTB-07), không theo lượt vào cửa

            LichPtService.KhungCheckIn khung = lichPtService.khungCheckIn(n.tenantId, clb);
            OffsetDateTime mo = u.batDau.minusMinutes(khung.moTruocPhut());
            if ("pending".equals(trangThai)) {
                u.khong(AccessReasonCode.NO_BOOKING_IN_WINDOW, "Lịch PT chưa được xác nhận");
            }
            if (clb != n.branchId) u.khong(AccessReasonCode.WRONG_CLUB, "Lịch PT ở " + u.clb);
            if (now.isBefore(mo) || !now.isBefore(u.ketThuc)) {
                u.khong(AccessReasonCode.NO_BOOKING_IN_WINDOW, "Ngoài khung vào cửa của buổi (từ "
                        + gio(mo, n.zone) + " tới " + gio(u.ketThuc, n.zone) + ")");
            }
            if ("frozen".equals(trangThaiGoi) || Boolean.TRUE.equals(r[13])) {
                u.khong(AccessReasonCode.PACKAGE_FROZEN, "Gói PT đang tạm khoá (bảo lưu)");
            }
            if (u.hopLe() && u.orderId != null && noQuaHan(n.tenantId, u.orderId, now)) {
                u.canhBao = "Khách có kỳ trả góp gói PT quá hạn — nhắc khách thanh toán.";
            }
            ra.add(u);
        }
        return ra;
    }

    /** CHK-04 / PAY-16: tổng các kỳ đến hạn trước hôm nay vượt số đã thu thuần của đơn (03/11: chỉ để cảnh báo). */
    private boolean noQuaHan(long tenantId, Long orderId, OffsetDateTime now) {
        if (orderId == null) return false;
        Object r = em.createNativeQuery("""
                        select coalesce((select sum(i.amount_due) from payment_installments i
                                          where i.tenant_id = :t and i.order_id = :o and i.due_at < :moc), 0)
                             > coalesce((select v.thu_thuan from v_cong_no_don v
                                          where v.tenant_id = :t and v.order_id = :o), 0)
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId)
                .setParameter("moc", now).getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    /** BR-80: hôm nay (giờ CLB) khách đã có lượt bị trừ tại CLB này chưa. */
    private boolean daTruHomNay(Nguoi n, long khachId, OffsetDateTime now) {
        Object r = em.createNativeQuery("""
                        select exists (select 1 from access_visits v where v.tenant_id = :t and v.customer_id = :kh
                                         and v.branch_id = :b and v.units_deducted > 0 and v.checked_in_at >= :dau)
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("b", n.branchId)
                .setParameter("dau", dauNgay(n, now)).getSingleResult();
        return Boolean.TRUE.equals(r);
    }

    /* ════════════════════════ Gói của khách (để xem) ════════════════════════ */

    private List<CheckInQuayViews.Goi> goi(Nguoi n, long khachId, OffsetDateTime now) {
        Map<Long, Object[]> goi = new LinkedHashMap<>();
        Map<Long, List<CheckInQuayViews.QuyenLoi>> quyenLoi = new LinkedHashMap<>();
        Map<Long, List<String>> clb = new LinkedHashMap<>();
        for (Object row : em.createNativeQuery("""
                        select m.id, m.membership_no, coalesce(pr.name, oi.description_snapshot), m.status,
                               m.valid_from, m.valid_until, e.usage_kind, e.is_unlimited, e.initial_units_snapshot,
                               (select coalesce(sum(u.delta_units), 0) from usage_ledger u
                                 where u.tenant_id = e.tenant_id and u.entitlement_id = e.id),
                               m.activation_block_code
                          from membership_participants p
                          join memberships m on m.tenant_id = p.tenant_id and m.id = p.membership_id
                          join order_items oi on oi.id = m.order_item_id
                          left join product_versions pv on pv.id = oi.product_version_id
                          left join products pr on pr.id = pv.product_id
                          left join membership_entitlements e on e.tenant_id = m.tenant_id and e.membership_id = m.id
                               and (e.participant_id is null or e.participant_id = p.id)
                         where p.tenant_id = :t and p.customer_id = :kh
                           and (p.valid_until is null or p.valid_until > :now)
                           and m.status <> 'cancelled' and (m.valid_until is null or m.valid_until > :han)
                         order by m.valid_until nulls last, m.id, e.id
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("now", now)
                .setParameter("han", now.minusDays(HIEN_HET_HAN_NGAY)).getResultList()) {
            Object[] r = (Object[]) row;
            long id = lng(r[0]);
            goi.putIfAbsent(id, r);
            List<CheckInQuayViews.QuyenLoi> ql = quyenLoi.computeIfAbsent(id, x -> new ArrayList<>());
            if (r[6] != null) {
                boolean kgh = Boolean.TRUE.equals(r[7]);
                ql.add(new CheckInQuayViews.QuyenLoi((String) r[6], kgh ? null : ((Number) r[9]).intValue(),
                        kgh || r[8] == null ? null : ((Number) r[8]).intValue()));
            }
        }
        if (!goi.isEmpty()) {
            for (Object row : em.createNativeQuery("""
                            select a.membership_id, b.name from membership_branch_access a join branches b on b.id = a.branch_id
                             where a.tenant_id = :t and a.membership_id in (:ids) order by b.name
                            """)
                    .setParameter("t", n.tenantId).setParameter("ids", goi.keySet()).getResultList()) {
                Object[] r = (Object[]) row;
                clb.computeIfAbsent(lng(r[0]), x -> new ArrayList<>()).add((String) r[1]);
            }
        }
        List<CheckInQuayViews.Goi> ra = new ArrayList<>();
        goi.forEach((id, r) -> ra.add(new CheckInQuayViews.Goi("goi", String.valueOf(id), (String) r[1],
                (String) r[2], (String) r[3], iso(odt(r[4])), iso(odt(r[5])), clb.getOrDefault(id, List.of()),
                quyenLoi.get(id), "scheduled".equals(r[3]) || ("pending".equals(r[3])
                        && vn.vfl.crm.service.membership.eligibility.ConditionCode.START_DATE_APPROVAL.equals(r[10])))));
        for (Object row : em.createNativeQuery("""
                        select t.id, t.code, p.name, t.status, t.issued_at, t.valid_to, t.service, t.mode,
                               t.units_total, t.units_used, b.name
                          from trial_passes t join products p on p.id = t.product_id join branches b on b.id = t.branch_id
                         where t.tenant_id = :t and t.customer_id = :kh and t.status <> 'cancelled'
                           and (t.valid_to is null or t.valid_to > :han)
                         order by t.id desc
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId)
                .setParameter("han", now.minusDays(HIEN_HET_HAN_NGAY)).getResultList()) {
            Object[] r = (Object[]) row;
            boolean theoBuoi = "sessions".equals(r[7]);
            Integer tong = theoBuoi ? ((Number) r[8]).intValue() : null;
            ra.add(new CheckInQuayViews.Goi("ve-trai-nghiem", String.valueOf(r[0]), (String) r[1], (String) r[2],
                    (String) r[3], iso(odt(r[4])), iso(odt(r[5])), List.of((String) r[10]),
                    List.of(new CheckInQuayViews.QuyenLoi("mbs".equals(r[6]) ? "access" : (String) r[6],
                            tong == null ? null : Math.max(0, tong - ((Number) r[9]).intValue()), tong)), false));
        }
        return ra;
    }

    /* ════════════════════════ Ghi ════════════════════════ */

    /**
     * Ghi lượt vào. Bản đầu không có check-out (CHK-05): lượt còn mở của khách tại CLB được đóng
     * {@code auto}, để chỉ mục "một lượt mở mỗi người mỗi CLB" (V0_1) vẫn đúng.
     */
    private AccessVisit ghiLuot(Nguoi n, long khachId, AccessVisit.AccessVisitBuilder v, int tru, String key,
                                OffsetDateTime now) {
        em.createNativeQuery("""
                        update access_visits set checked_out_at = greatest(:now, checked_in_at), checkout_source = 'auto',
                               updated_at = now()
                         where tenant_id = :t and branch_id = :b and customer_id = :kh and checked_out_at is null
                        """)
                .setParameter("now", now).setParameter("t", n.tenantId).setParameter("b", n.branchId)
                .setParameter("kh", khachId).executeUpdate();
        AccessVisit visit = v
                .tenant(em.getReference(Tenant.class, n.tenantId))
                .branch(em.getReference(Branch.class, n.branchId))
                .customer(em.getReference(Customer.class, khachId))
                .checkedInAt(now)
                .checkinBy(em.getReference(User.class, n.userId))
                .unitsDeducted(tru)
                .idempotencyKey(key != null ? key : "quay:" + khachId + ":" + n.branchId + ":" + UUID.randomUUID())
                .build();
        em.persist(visit);
        em.flush();
        return visit;
    }

    /**
     * PTB-06: lễ tân cho khách vào cửa tại quầy → buổi PT đã xác nhận của khách tại CLB, từ giờ mở check-in tới
     * hết giờ buổi, chuyển "Khách đã vào cửa" (đến muộn quá ân hạn vẫn ghi nhận, vì lịch không còn tự đánh Vắng).
     *
     * <p>Sổ lỗi #8: quét mặt ra vào ở máy cửa KHÔNG check-in buổi PT — lễ tân check-in PT riêng ở Lịch PT
     * (tay có lý do, hoặc nút Face ID chờ khách quét trên máy / camera).
     */
    private String checkInLichPt(Nguoi n, AccessVisit visit, Long uuTien, OffsetDateTime now) {
        boolean faceDevice = !em.createNativeQuery(
                        "select 1 from face_devices where tenant_id = :t and system_user_id = :u limit 1")
                .setParameter("t", n.tenantId).setParameter("u", n.userId).getResultList().isEmpty();
        if (faceDevice) return null;
        LichPtService.KhungCheckIn khung = lichPtService.khungCheckIn(n.tenantId, n.branchId);
        List<?> ds = em.createNativeQuery("""
                        select b.id from bookings b join sessions s on s.tenant_id = b.tenant_id and s.id = b.session_id
                         where b.tenant_id = :t and b.customer_id = :kh and s.branch_id = :br and b.status = 'confirmed'
                           and not b.is_trial and s.session_kind = 'pt' and s.status <> 'cancelled'
                           and s.starts_at <= :den and s.ends_at > :tu
                           and not exists (select 1 from access_visits v where v.tenant_id = b.tenant_id
                                             and v.booking_id = b.id and v.id <> :visit)
                         order by (b.id = :uu) desc, s.starts_at limit 1
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", visit.getCustomer().getId())
                .setParameter("br", n.branchId)
                .setParameter("den", now.plusMinutes(khung.moTruocPhut()))
                .setParameter("tu", now)
                .setParameter("uu", uuTien == null ? -1L : uuTien).setParameter("visit", visit.getId())
                .getResultList();
        if (ds.isEmpty()) return null;
        long bookingId = lng(ds.getFirst());
        if (lichPtService.ghiNhanVaoCuaTaiQuay(n.tenantId, n.userId, bookingId, "Vào cửa tại quầy")) {
            if (visit.getBookingId() == null) {
                visit.setBookingId(bookingId);
                em.flush();
            }
            return String.valueOf(bookingId);
        }
        return null;
    }

    private AccessAttempt ghiTuChoi(Nguoi n, Long khachId, Long participantId, Long trialPassId, String ma,
                                    String ly, OffsetDateTime now) {
        AccessAttempt a = AccessAttempt.builder()
                .tenant(em.getReference(Tenant.class, n.tenantId))
                .branch(em.getReference(Branch.class, n.branchId))
                .participant(participantId == null ? null : em.getReference(MembershipParticipant.class, participantId))
                .customerId(khachId)
                .trialPassId(trialPassId)
                .attemptedAt(now)
                .result("denied")
                .reasonCode(ma)
                .reasonDetail(ly)
                .deviceCode("quay")
                .operatorUser(em.getReference(User.class, n.userId))
                .build();
        em.persist(a);
        em.flush();
        log.debug("Check-in tại quầy bị từ chối ở CLB {}: {}", n.branchId, ma);
        return a;
    }

    private void ghiDat(Nguoi n, long khachId, AccessVisit visit, OffsetDateTime now, String ghiChu) {
        em.persist(AccessAttempt.builder()
                .tenant(em.getReference(Tenant.class, n.tenantId))
                .branch(em.getReference(Branch.class, n.branchId))
                .participant(visit.getParticipant())
                .customerId(khachId)
                .trialPassId(visit.getTrialPassId())
                .accessVisit(visit)
                .attemptedAt(now)
                .result("allowed")
                .reasonDetail(ghiChu)
                .deviceCode("quay")
                .operatorUser(em.getReference(User.class, n.userId))
                .build());
        em.flush();
    }

    /** CHK-05: lượt vào trong 30 phút tại CLB (kể cả vé trải nghiệm quét ở màn Lead) → báo, không tạo lượt. */
    private CheckInQuayViews.KetQua trung(Nguoi n, long khachId, OffsetDateTime now) {
        CheckInQuayViews.Luot vua = vuaVao(n, khachId, now);
        if (vua != null) {
            return new CheckInQuayViews.KetQua("trung", AccessReasonCode.DUPLICATE_CHECKIN,
                    "Khách vừa vào cửa lúc " + gio(OffsetDateTime.parse(vua.luc()), n.zone) + " — không tạo lượt mới.",
                    vua, vua.quyen(), 0, null, null, null);
        }
        Object ve = em.createNativeQuery("""
                        select max(u.used_at) from trial_pass_uses u join trial_passes t on t.id = u.trial_pass_id
                         where u.tenant_id = :t and t.customer_id = :kh and u.branch_id = :b and u.use_kind = 'checkin'
                           and u.used_at > :tu
                        """)
                .setParameter("t", n.tenantId).setParameter("kh", khachId).setParameter("b", n.branchId)
                .setParameter("tu", now.minus(CHONG_TRUNG)).getSingleResult();
        if (ve == null) return null;
        return new CheckInQuayViews.KetQua("trung", AccessReasonCode.DUPLICATE_CHECKIN,
                "Khách vừa vào cửa bằng vé trải nghiệm lúc " + gio(odt(ve), n.zone) + " — không tạo lượt mới.",
                null, null, 0, null, null, null);
    }

    private CheckInQuayViews.Luot vuaVao(Nguoi n, long khachId, OffsetDateTime now) {
        List<CheckInQuayViews.Luot> ds = luot(n, " and x.loai = 'vao' and x.customer_id = :kh and x.branch_id = :b"
                + " and x.luc > :tu", Map.of("kh", khachId, "b", n.branchId, "tu", now.minus(CHONG_TRUNG)), 1);
        return ds.isEmpty() ? null : ds.getFirst();
    }

    /* ════════════════════════ Đọc lượt ════════════════════════ */

    /** Phần FROM … WHERE của danh sách lượt — dùng chung cho câu lấy trang và câu đếm. */
    private static final String SQL_LUOT_TU = """
              from (
                    select 'vao' as loai, v.id, v.visit_kind as kieu, v.checked_in_at as luc, v.branch_id,
                           cast(null as varchar) as ma, v.override_reason as ghi_chu,
                           coalesce(m.membership_no, tp.code) as quyen, v.units_deducted as tru,
                           v.checkin_by as nguoi, v.customer_id, v.tenant_id
                      from access_visits v
                      left join membership_entitlements en on en.id = v.entitlement_id
                      left join memberships m on m.id = en.membership_id
                      left join trial_passes tp on tp.id = v.trial_pass_id
                     where v.tenant_id = :t
                    union all
                    select 'tu-choi', a.id, null, a.attempted_at, a.branch_id, a.reason_code, a.reason_detail,
                           tp.code, 0, a.operator_user_id, a.customer_id, a.tenant_id
                      from access_attempts a
                      left join trial_passes tp on tp.id = a.trial_pass_id
                     where a.tenant_id = :t and a.result = 'denied'
                   ) x
              join branches b on b.id = x.branch_id
              left join customers c on c.id = x.customer_id
              left join users u on u.id = x.nguoi
              left join employees e on e.id = u.employee_id
             where x.tenant_id = :t %s
            """;

    private static final String SQL_LUOT = """
            select x.loai, x.id, x.kieu, cast(floor(extract(epoch from x.luc) * 1000) as bigint), x.branch_id, b.name,
                   x.ma, x.ghi_chu, x.quyen, x.tru, coalesce(e.full_name, u.login), x.customer_id, c.full_name,
                   c.customer_code
            """ + SQL_LUOT_TU + """
             order by x.luc desc, x.id desc
             limit %d offset %d
            """;

    private List<CheckInQuayViews.Luot> luot(Nguoi n, String dieuKien, Map<String, Object> thamSo, int toiDa) {
        return luot(n, dieuKien, thamSo, toiDa, 0);
    }

    private long demLuot(Nguoi n, String dieuKien, Map<String, Object> thamSo) {
        Query q = em.createNativeQuery("select count(*) " + SQL_LUOT_TU.formatted(dieuKien)).setParameter("t", n.tenantId);
        thamSo.forEach(q::setParameter);
        return ((Number) q.getSingleResult()).longValue();
    }

    private List<CheckInQuayViews.Luot> luot(Nguoi n, String dieuKien, Map<String, Object> thamSo, int toiDa, int boQua) {
        Query q = em.createNativeQuery(SQL_LUOT.formatted(dieuKien, toiDa, boQua)).setParameter("t", n.tenantId);
        thamSo.forEach(q::setParameter);
        List<CheckInQuayViews.Luot> ra = new ArrayList<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            ra.add(new CheckInQuayViews.Luot(String.valueOf(r[1]), (String) r[0], (String) r[2],
                    Instant.ofEpochMilli(((Number) r[3]).longValue()).toString(), String.valueOf(r[4]),
                    (String) r[5], (String) r[6], (String) r[7], (String) r[8], ((Number) r[9]).intValue(),
                    (String) r[10], r[11] == null ? null : String.valueOf(r[11]), (String) r[12], (String) r[13]));
        }
        return ra;
    }

    private CheckInQuayViews.Luot motLuot(Nguoi n, long visitId) {
        return luot(n, " and x.loai = 'vao' and x.id = :v", Map.of("v", visitId), 1).getFirst();
    }

    private CheckInQuayViews.Luot luotTuChoi(Nguoi n, long attemptId) {
        return luot(n, " and x.loai = 'tu-choi' and x.id = :a", Map.of("a", attemptId), 1).getFirst();
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    /** Người đang thao tác tại một CLB: có CHECKIN_PERFORM ở đó. */
    private record Nguoi(TenantUserPrincipal principal, long tenantId, long userId, long branchId, String tenClb,
                         ZoneId zone) {
    }

    private Nguoi nguoi(Long locationId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new ProblemException(401, "Phiên đăng nhập không hợp lệ.");
        if (locationId == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        long tenantId = p.getActiveTenantId();
        List<?> clb = em.createNativeQuery(
                        "select name, timezone from branches where tenant_id = :t and id = :b and is_active")
                .setParameter("t", tenantId).setParameter("b", locationId).getResultList();
        if (clb.isEmpty()) throw ProblemException.notFound("Không tìm thấy CLB.");
        boolean duocVao = permissionEvaluator.hasPermission(p, QUYEN_VAO, locationId);
        if (!duocVao) {
            throw new ProblemException(403, "Bạn không có quyền check-in ở CLB này.", null, "PERMISSION_DENIED");
        }
        Object[] r = (Object[]) clb.getFirst();
        ZoneId zone;
        try {
            zone = r[1] == null ? VN : ZoneId.of((String) r[1]);
        } catch (RuntimeException e) {
            zone = VN;
        }
        return new Nguoi(p, tenantId, p.getUserId(), locationId, (String) r[0], zone);
    }

    /**
     * Xác thực tài khoản Quản lý nhập tại quầy và kiểm CHECKIN_OVERRIDE của CHÍNH tài khoản đó tại CLB.
     * Mật khẩu không ra khỏi hàm này: không log, không lưu, không đưa vào thông báo lỗi.
     */
    private TenantUserPrincipal quanLyDuyet(Nguoi n, String login, String matKhau) {
        String khoa = KHOA_REDIS_NHAP_SAI + n.tenantId + ":" + login.toLowerCase();
        String daSai = redis.opsForValue().get(khoa);
        if (daSai != null && Integer.parseInt(daSai) >= NHAP_SAI_TOI_DA) {
            throw new ProblemException(429, "Nhập sai quá " + NHAP_SAI_TOI_DA + " lần — thử lại sau "
                    + KHOA_NHAP_SAI.toMinutes() + " phút.", null, "TOO_MANY_ATTEMPTS");
        }
        TenantUserPrincipal ql = authService.xacThucTaiCho(n.tenantId, login, matKhau).orElse(null);
        boolean duoc = ql != null
                && (permissionEvaluator.hasPermission(ql, QUYEN_NGOAI_LE, n.branchId)
                    || coVaiTroQuanLyTaiClb(ql, n.branchId));
        if (!duoc) {
            Long lan = redis.opsForValue().increment(khoa);
            if (lan != null && lan == 1L) redis.expire(khoa, KHOA_NHAP_SAI);
            log.warn("Duyệt ngoại lệ check-in bị từ chối: lễ tân {} nhập tài khoản quản lý {} tại CLB {} (lần sai {})",
                    n.userId, login, n.branchId, lan);
            throw new ProblemException(403,
                    "Tài khoản quản lý không đúng hoặc không có quyền cho vào ngoại lệ ở CLB này.",
                    null, "PERMISSION_DENIED");
        }
        redis.delete(khoa);
        return ql;
    }

    /**
     * Nhánh dự phòng khi DB chưa cấp CHECKIN_OVERRIDE: vai trò quản lý phải ở CẤP CÔNG TY (không gắn CLB
     * nào) hoặc gắn ĐÚNG CLB đang check-in — Quản lý CLB B không duyệt được ngoại lệ ở CLB A. Cùng luật
     * phạm vi với {@code PermissionEvaluator}.
     */
    private static boolean coVaiTroQuanLyTaiClb(TenantUserPrincipal ql, Long branchId) {
        java.util.Map<Long, java.util.Set<String>> theoClb =
                ql.getBranchRoles() == null ? java.util.Map.of() : ql.getBranchRoles();
        java.util.Set<String> chiGanClb = new java.util.HashSet<>();
        theoClb.values().forEach(chiGanClb::addAll);
        java.util.Set<String> taiClb = branchId == null ? java.util.Set.of() : theoClb.getOrDefault(branchId, java.util.Set.of());
        return ql.getRoles().stream().anyMatch(r -> VAI_TRO_NGOAI_LE.contains(r)
                && (taiClb.contains(r) || !chiGanClb.contains(r)));
    }

    private record Khach(long id, String ma, String maHoiVien, String ten, String sdt, Integer namSinh, String anh,
                         boolean luuTru, String trangThaiHoiVien) {
        /** CHK-04: hồ sơ khách bị chặn vào cửa — hội viên bị chặn / lưu trữ, hoặc hồ sơ khách đã lưu trữ. */
        boolean biChan() {
            return luuTru || "blocked".equals(trangThaiHoiVien) || "archived".equals(trangThaiHoiVien);
        }
    }

    private Khach khach(long tenantId, long khachId) {
        List<?> ds = em.createNativeQuery("""
                        select c.id, c.customer_code, m.member_code, c.full_name, c.phone,
                               cast(extract(year from c.date_of_birth) as integer), c.avatar_url,
                               c.archived_at is not null, m.status
                          from customers c left join members m on m.tenant_id = c.tenant_id and m.customer_id = c.id
                         where c.tenant_id = :t and c.id = :kh
                        """)
                .setParameter("t", tenantId).setParameter("kh", khachId).getResultList();
        if (ds.isEmpty()) return null;
        Object[] r = (Object[]) ds.getFirst();
        return new Khach(lng(r[0]), (String) r[1], (String) r[2], (String) r[3], (String) r[4],
                r[5] == null ? null : ((Number) r[5]).intValue(), (String) r[6], Boolean.TRUE.equals(r[7]),
                (String) r[8]);
    }

    /** Khoá dòng khách: hai lần bấm đồng thời cho cùng khách đi tuần tự (chống trùng 30 phút). */
    private void khoaKhach(long tenantId, long khachId) {
        if (em.createNativeQuery("select id from customers where tenant_id = :t and id = :kh for update")
                .setParameter("t", tenantId).setParameter("kh", khachId).getResultList().isEmpty()) {
            throw khongThayKhach();
        }
    }

    private static ProblemException khongThayKhach() {
        return new ProblemException(404, "Không tìm thấy khách.", null, AccessReasonCode.CUSTOMER_NOT_FOUND);
    }

    private OffsetDateTime dauNgay(Nguoi n, OffsetDateTime now) {
        return now.atZoneSameInstant(n.zone).toLocalDate().atStartOfDay(n.zone).toOffsetDateTime();
    }

    private static long id(String s, String field, String msg) {
        Long v = LeadFlow.parseIdOrNull(s);
        if (v == null) throw ProblemException.field(400, msg, field, msg);
        return v;
    }

    private static Long motSo(Query q) {
        List<?> ds = q.getResultList();
        return ds.isEmpty() || ds.getFirst() == null ? null : ((Number) ds.getFirst()).longValue();
    }

    private static long lng(Object o) {
        return ((Number) o).longValue();
    }

    /** Native query trả timestamptz dưới dạng OffsetDateTime / Instant / Timestamp tuỳ driver. */
    private static OffsetDateTime odt(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime t) return t;
        if (o instanceof Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.time.ZonedDateTime z) return z.toOffsetDateTime();
        throw new IllegalStateException("Kiểu thời gian lạ: " + o.getClass());
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toInstant().toString();
    }

    private static String gio(OffsetDateTime t, ZoneId zone) {
        return t.atZoneSameInstant(zone).toLocalTime().withSecond(0).withNano(0).toString();
    }
}
