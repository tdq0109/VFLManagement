package vn.vfl.crm.service.khuonmat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.checkin.CheckInQuayViews;
import vn.vfl.crm.dto.khuonmat.KhuonMatViews.KetQuaNhan;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.service.access.CheckInQuayService;
import vn.vfl.crm.service.thongbao.ThongBaoGhi;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Xử lý một sự kiện nhận diện đã nằm trong nhật ký {@code face_device_events}.
 *
 * <p>Chạy dưới phiên TÀI KHOẢN HỆ THỐNG của máy (do {@link ThietBiKhuonMatNhan} đặt vào SecurityContext), nên
 * {@code TenantContextAspect} đặt tenant như một request thường và {@link CheckInQuayService} kiểm
 * {@code CHECKIN_PERFORM} của tài khoản máy tại CLB, ghi {@code checkin_by} = tài khoản máy.
 *
 * <h2>Thứ tự</h2>
 * <ol>
 *   <li>Bỏ qua ({@code ignored}): không phải {@code RecPush}, máy không xác thực ({@code VerifyStatus != 1}),
 *       người lạ ({@code PersonType != 0}), độ tương đồng dưới ngưỡng của máy.</li>
 *   <li>Ghép người: bảng {@code face_device_persons}; chưa có thì tự khớp {@code customId} trên máy với mã khách /
 *       mã hội viên / mã nhân viên (đúng một kết quả). Không ra ai → {@code unmapped}, chờ ghép tay.</li>
 *   <li>Hội viên → {@link CheckInQuayService#vaoCua} (luật CHK-02…05 giữ nguyên). Sự kiện vào cửa cũ hơn
 *       {@code stale_after_seconds} (máy gửi bù) → {@code stale}, không tự trừ lượt.</li>
 *   <li>Nhân viên → {@code employee_attendance} theo GIỜ MÁY: lần nhận diện đầu trong ngày là giờ vào, các lần
 *       sau đẩy giờ ra. Gửi bù vẫn ghi (giờ công không phụ thuộc lúc nhận).</li>
 * </ol>
 * Cửa do MÁY mở; CRM chỉ ghi nhận. Bị từ chối ({@code denied}) nghĩa là người đó đã vào dù CRM không cho —
 * lễ tân / quản lý nhận thông báo.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ThietBiKhuonMatXuLy {

    static final String NGUON_CHAM_CONG = "face_device";
    /** Đóng phiên mở từ ngày trước khi máy chỉ thấy nhân viên một lần trong ngày đó. */
    static final String LY_DO_THIEU_GIO_RA = "Máy khuôn mặt: chỉ có giờ vào, thiếu lần quét ra — quản lý bổ sung giờ ra.";

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final CheckInQuayService checkIn;
    private final ThongBaoGhi thongBao;

    /** Một dòng nhật ký kèm cấu hình máy. */
    private record Dong(long id, long tenantId, long deviceId, long branchId, String sn, String model, String tenMay,
                        String mucDich, BigDecimal nguong, int giayCu, long systemUserId, String eventType,
                        String recordId, String personId, String personName, String customId, String personType,
                        String verifyStatus, BigDecimal similarity, OffsetDateTime luc, String status) {
    }

    private record Ghep(String loai, long id) {
    }

    /**
     * @param boQuaCu  Quản lý đã xác minh một sự kiện {@code stale}: vẫn ghi lượt (giờ ghi là lúc xử lý)
     * @param nguoiXuLy người bấm "Xử lý lại" (null = tự động từ webhook)
     */
    @Transactional
    public KetQuaNhan xuLy(long eventId, boolean boQuaCu, Long nguoiXuLy) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        if (p == null) throw new IllegalStateException("Thiếu phiên tài khoản máy khi xử lý sự kiện khuôn mặt.");
        long tenantId = p.getActiveTenantId();
        Dong d = dong(tenantId, eventId);
        if (d == null) throw new IllegalStateException("Không thấy sự kiện khuôn mặt " + eventId);
        if (!"received".equals(d.status())) {
            // Đã có kết quả (bridge gửi lại sau khi lượt trước đã xong): trả đúng kết quả cũ.
            return ketQua(d, d.status());
        }

        // 1. Không phải một lần nhận diện hợp lệ.
        String boQua = lyDoBoQua(d);
        if (boQua != null) return ket(d, "ignored", null, null, null, null, null, null, null, null, boQua, nguoiXuLy);

        // 2. Ghép người.
        Ghep g = ghep(d);
        if (g == null) {
            return ket(d, "unmapped", null, null, null, null, null, null, null, null,
                    "Người \"" + nvl(d.personName(), d.personId()) + "\" (mã máy " + d.personId()
                            + ") chưa ghép với khách / nhân viên CRM", nguoiXuLy);
        }

        // 3. Nhân viên → chấm công.
        if ("employee".equals(g.loai())) {
            if ("member_checkin".equals(d.mucDich())) {
                return ket(d, "ignored", "employee", null, g.id(), null, null, null, null, null,
                        "Máy chỉ dùng cho hội viên vào cửa — không chấm công", nguoiXuLy);
            }
            return chamCong(d, g.id(), nguoiXuLy);
        }

        // 4. Hội viên → vào cửa.
        if ("staff_attendance".equals(d.mucDich())) {
            return ket(d, "ignored", "customer", g.id(), null, null, null, null, null, null,
                    "Máy chỉ chấm công nhân viên — không ghi lượt vào cửa", nguoiXuLy);
        }
        long tre = Duration.between(d.luc(), OffsetDateTime.now()).getSeconds();
        if (!boQuaCu && tre > d.giayCu()) {
            return ket(d, "stale", "customer", g.id(), null, null, null, null, null, null,
                    "Sự kiện cũ " + (tre / 60) + " phút (máy gửi bù) — không tự trừ lượt; Quản lý xác minh rồi xử lý lại",
                    nguoiXuLy);
        }
        return vaoCua(d, g.id(), nguoiXuLy);
    }

    /* ════════════════════════ Hội viên ════════════════════════ */

    private KetQuaNhan vaoCua(Dong d, long khachId, Long nguoiXuLy) {
        String khoa = khoaChongLap(d);
        CheckInQuayViews.KetQua kq = checkIn.vaoCua(new CheckInQuayViews.VaoCua(String.valueOf(khachId),
                String.valueOf(d.branchId()), null, khoa));
        String maMay = maThietBi(d);
        Long visitId = null;
        Long attemptId = null;
        switch (kq.ketQua()) {
            case "cho-vao" -> {
                visitId = kq.luot() == null ? null : Long.valueOf(kq.luot().id());
                attemptId = visitId == null ? null : motSo(em.createNativeQuery("""
                                select id from access_attempts where tenant_id = :t and access_visit_id = :v
                                 order by id limit 1""")
                        .setParameter("t", d.tenantId()).setParameter("v", visitId));
                // Lượt do máy tạo (khoá chống lặp của máy) → đánh dấu nguồn là máy, không phải "quay".
                if (visitId != null && khoa.equals(khoaCuaLuot(d.tenantId(), visitId))) {
                    em.createNativeQuery("""
                                    update access_attempts set device_code = :m
                                     where tenant_id = :t and access_visit_id = :v and device_code = 'quay'""")
                            .setParameter("m", maMay).setParameter("t", d.tenantId()).setParameter("v", visitId)
                            .executeUpdate();
                }
                return ket(d, "processed", "customer", khachId, null, visitId, attemptId, null, null,
                        null, kq.canhBao(), nguoiXuLy);
            }
            case "tu-choi" -> {
                attemptId = kq.luot() == null ? null : Long.valueOf(kq.luot().id());
                if (attemptId != null) {
                    em.createNativeQuery("update access_attempts set device_code = :m where tenant_id = :t and id = :a")
                            .setParameter("m", maMay).setParameter("t", d.tenantId()).setParameter("a", attemptId)
                            .executeUpdate();
                }
                baoTuChoi(d, khachId, kq);
                return ket(d, "denied", "customer", khachId, null, null, attemptId, null, null,
                        kq.maLyDo(), kq.lyDo(), nguoiXuLy);
            }
            default -> {
                // "trung": CHK-05 — đã vào trong 30 phút, không trừ thêm.
                visitId = kq.luot() == null || !"vao".equals(kq.luot().loai()) ? null : Long.valueOf(kq.luot().id());
                return ket(d, "duplicate", "customer", khachId, null, visitId, null, null, null,
                        kq.maLyDo(), kq.lyDo(), nguoiXuLy);
            }
        }
    }

    /** D5: CRM từ chối nhưng máy đã mở cửa — báo người check-in tại CLB (trừ tài khoản máy). */
    private void baoTuChoi(Dong d, long khachId, CheckInQuayViews.KetQua kq) {
        Set<Long> nhan = new LinkedHashSet<>(thongBao.nguoiCoQuyen(d.tenantId(), MaQuyenSrs.CHECKIN_PERFORM, d.branchId()));
        nhan.removeAll(taiKhoanMay(d.tenantId()));
        if (nhan.isEmpty()) return;
        String ten = kq.luot() != null && kq.luot().khachTen() != null ? kq.luot().khachTen() : nvl(d.personName(), "Khách");
        thongBao.gui(d.tenantId(), nhan, new ThongBaoGhi.Viec(ThietBiKhuonMatGhi.TB_TU_CHOI, "FaceDeviceEvent", d.id(),
                d.branchId(), "warning", ten + " vào bằng khuôn mặt nhưng không đủ điều kiện",
                "Máy " + nvl(d.tenMay(), d.sn()) + " đã mở cửa lúc " + gio(d.luc()) + ". Lý do CRM từ chối: "
                        + nvl(kq.lyDo(), kq.maLyDo()) + ". Mời khách ra quầy (khách id " + khachId + ").",
                null));
    }

    /* ════════════════════════ Nhân viên ════════════════════════ */

    /**
     * Một phiên chấm công từ máy mỗi nhân viên mỗi ngày (giờ CLB): lần đầu là giờ vào, lần cuối là giờ ra.
     * Sự kiện đến không theo thứ tự (gửi bù) vẫn cho đúng khoảng [sớm nhất, muộn nhất].
     */
    private KetQuaNhan chamCong(Dong d, long nhanVienId, Long nguoiXuLy) {
        Object[] nv = (Object[]) em.createNativeQuery("""
                        select employment_status, full_name from employees where tenant_id = :t and id = :e for update""")
                .setParameter("t", d.tenantId()).setParameter("e", nhanVienId).getSingleResult();
        if ("terminated".equals(nv[0])) {
            return ket(d, "denied", "employee", null, nhanVienId, null, null, null, null, "EMPLOYEE_TERMINATED",
                    "Nhân viên " + nv[1] + " đã nghỉ việc — không chấm công", nguoiXuLy);
        }
        ZoneId zone = muiGio(d.tenantId(), d.branchId());
        OffsetDateTime dau = d.luc().atZoneSameInstant(zone).toLocalDate().atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime luc = d.luc();

        List<?> cung = em.createNativeQuery("""
                        select id, clock_in_at, clock_out_at from employee_attendance
                         where tenant_id = :t and employee_id = :e and source = :src and approval_status <> 'rejected'
                           and clock_in_at >= :dau and clock_in_at < :den
                         order by clock_in_at limit 1""")
                .setParameter("t", d.tenantId()).setParameter("e", nhanVienId).setParameter("src", NGUON_CHAM_CONG)
                .setParameter("dau", dau).setParameter("den", dau.plusDays(1)).getResultList();
        if (!cung.isEmpty()) {
            Object[] r = (Object[]) cung.getFirst();
            long id = ((Number) r[0]).longValue();
            OffsetDateTime vao = odt(r[1]);
            OffsetDateTime ra = odt(r[2]);
            OffsetDateTime vaoMoi = luc.isBefore(vao) ? luc : vao;
            OffsetDateTime cuoi = ra == null ? vao : ra;
            OffsetDateTime raMoi = luc.isAfter(cuoi) ? luc : cuoi;
            if (!raMoi.isAfter(vaoMoi)) raMoi = null; // ck_employee_attendance_1: giờ ra phải sau giờ vào
            String hanhDong = vaoMoi.isEqual(vao) && java.util.Objects.equals(raMoi, ra) ? "no_change"
                    : luc.isBefore(vao) ? "clock_in" : "clock_out";
            if (!"no_change".equals(hanhDong)) {
                em.createNativeQuery("""
                                update employee_attendance set clock_in_at = :vao, clock_out_at = :ra, updated_at = now()
                                 where tenant_id = :t and id = :id""")
                        .setParameter("vao", vaoMoi).setParameter("ra", raMoi)
                        .setParameter("t", d.tenantId()).setParameter("id", id).executeUpdate();
            }
            return ket(d, "processed", "employee", null, nhanVienId, null, null, id, hanhDong, null, null, nguoiXuLy);
        }

        // Ngày mới. Phiên còn mở (uq_employee_open_attendance: một phiên mở / nhân viên).
        List<?> mo = em.createNativeQuery("""
                        select id, clock_in_at, source from employee_attendance
                         where tenant_id = :t and employee_id = :e and clock_out_at is null and approval_status <> 'rejected'""")
                .setParameter("t", d.tenantId()).setParameter("e", nhanVienId).getResultList();
        for (Object o : mo) {
            Object[] r = (Object[]) o;
            OffsetDateTime vao = odt(r[1]);
            if (NGUON_CHAM_CONG.equals(r[2]) && vao.isBefore(dau)) {
                // Ngày trước máy chỉ thấy một lần: đóng phiên đó (không bịa giờ ra), để quản lý bổ sung.
                em.createNativeQuery("""
                                update employee_attendance set clock_out_at = clock_in_at + interval '1 second',
                                       adjustment_reason = :ly, updated_at = now()
                                 where tenant_id = :t and id = :id""")
                        .setParameter("ly", LY_DO_THIEU_GIO_RA).setParameter("t", d.tenantId())
                        .setParameter("id", ((Number) r[0]).longValue()).executeUpdate();
            } else {
                return ket(d, "error", "employee", null, nhanVienId, null, null, null, null, "OPEN_ATTENDANCE",
                        "Nhân viên " + nv[1] + " đang có phiên chấm công mở (nguồn " + r[2] + ", vào lúc " + gio(vao)
                                + ") — đóng phiên đó trước", nguoiXuLy);
            }
        }
        Number id = (Number) em.createNativeQuery("""
                        insert into employee_attendance (tenant_id, employee_id, branch_id, clock_in_at, source,
                               approval_status, idempotency_key)
                        values (:t, :e, :b, :vao, :src, 'pending', :k)
                        returning id""")
                .setParameter("t", d.tenantId()).setParameter("e", nhanVienId).setParameter("b", d.branchId())
                .setParameter("vao", luc).setParameter("src", NGUON_CHAM_CONG).setParameter("k", khoaChongLap(d))
                .getSingleResult();
        return ket(d, "processed", "employee", null, nhanVienId, null, null, id.longValue(), "clock_in", null, null,
                nguoiXuLy);
    }

    /* ════════════════════════ Ghép người ════════════════════════ */

    private Ghep ghep(Dong d) {
        List<?> co = em.createNativeQuery("""
                        select customer_id, employee_id, device_person_name from face_device_persons
                         where tenant_id = :t and device_id = :d and device_person_id = :p""")
                .setParameter("t", d.tenantId()).setParameter("d", d.deviceId()).setParameter("p", d.personId())
                .getResultList();
        if (!co.isEmpty()) {
            Object[] r = (Object[]) co.getFirst();
            if (d.personName() != null && !d.personName().equals(r[2])) {
                em.createNativeQuery("""
                                update face_device_persons set device_person_name = :n, updated_at = now()
                                 where tenant_id = :t and device_id = :d and device_person_id = :p""")
                        .setParameter("n", d.personName()).setParameter("t", d.tenantId())
                        .setParameter("d", d.deviceId()).setParameter("p", d.personId()).executeUpdate();
            }
            return r[0] != null ? new Ghep("customer", ((Number) r[0]).longValue())
                    : new Ghep("employee", ((Number) r[1]).longValue());
        }
        String ma = d.customId();
        if (ma == null) return null;
        @SuppressWarnings("unchecked")
        List<Object[]> khop = em.createNativeQuery("""
                        select distinct 'customer', c.id from customers c
                         where c.tenant_id = :t and upper(c.customer_code) = :ma and c.archived_at is null
                        union
                        select distinct 'customer', m.customer_id from members m
                         where m.tenant_id = :t and upper(m.member_code) = :ma and m.customer_id is not null
                        union
                        select distinct 'employee', e.id from employees e
                         where e.tenant_id = :t and upper(e.employee_code) = :ma
                        """)
                .setParameter("t", d.tenantId()).setParameter("ma", ma.toUpperCase()).getResultList();
        if (khop.size() != 1) {
            if (khop.size() > 1) log.warn("customId '{}' trên máy {} khớp {} hồ sơ — chờ ghép tay", ma, d.sn(), khop.size());
            return null;
        }
        Ghep g = new Ghep((String) khop.getFirst()[0], ((Number) khop.getFirst()[1]).longValue());
        em.createNativeQuery("""
                        insert into face_device_persons (tenant_id, device_id, device_person_id, device_person_name,
                               customer_id, employee_id, matched_by)
                        values (:t, :d, :p, cast(:n as varchar), cast(:c as bigint), cast(:e as bigint), 'auto_custom_id')
                        on conflict (device_id, device_person_id) do nothing""")
                .setParameter("t", d.tenantId()).setParameter("d", d.deviceId()).setParameter("p", d.personId())
                .setParameter("n", d.personName())
                .setParameter("c", "customer".equals(g.loai()) ? g.id() : null)
                .setParameter("e", "employee".equals(g.loai()) ? g.id() : null)
                .executeUpdate();
        log.info("Máy {}: tự ghép người {} ↔ {} {} theo customId", d.sn(), d.personId(), g.loai(), g.id());
        return g;
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private static String lyDoBoQua(Dong d) {
        if (d.eventType() != null && !"RecPush".equalsIgnoreCase(d.eventType())) {
            return "Không phải sự kiện nhận diện (" + d.eventType() + ")";
        }
        if (!"1".equals(d.verifyStatus())) return "Máy không xác thực được người này (VerifyStatus=" + d.verifyStatus() + ")";
        if (d.personType() != null && !"0".equals(d.personType())) {
            return "Người lạ / không có trong danh sách trắng (PersonType=" + d.personType() + ")";
        }
        if (d.personId() == null) return "Sự kiện không có personId";
        if (d.nguong() != null && (d.similarity() == null || d.similarity().compareTo(d.nguong()) < 0)) {
            return "Độ tương đồng " + d.similarity() + " dưới ngưỡng " + d.nguong() + " của máy";
        }
        return null;
    }

    private Dong dong(long tenantId, long eventId) {
        List<?> ds = em.createNativeQuery("""
                        select e.id, e.tenant_id, e.device_id, e.branch_id, d.device_sn, d.model, d.name, d.purpose,
                               d.min_similarity, d.stale_after_seconds, d.system_user_id, e.event_type, e.record_id,
                               e.device_person_id, e.person_name, e.custom_id, e.person_type, e.verify_status,
                               e.similarity, e.event_time, e.status
                          from face_device_events e join face_devices d on d.id = e.device_id
                         where e.tenant_id = :t and e.id = :e
                           for update of e""")
                .setParameter("t", tenantId).setParameter("e", eventId).getResultList();
        if (ds.isEmpty()) return null;
        Object[] r = (Object[]) ds.getFirst();
        return new Dong(lng(r[0]), lng(r[1]), lng(r[2]), lng(r[3]), (String) r[4], (String) r[5], (String) r[6],
                (String) r[7], (BigDecimal) r[8], ((Number) r[9]).intValue(), lng(r[10]), (String) r[11],
                (String) r[12], (String) r[13], (String) r[14], ThietBiKhuonMatGhi.cat((String) r[15], 80),
                (String) r[16], (String) r[17], (BigDecimal) r[18], odt(r[19]), (String) r[20]);
    }

    private KetQuaNhan ket(Dong d, String status, String loai, Long khachId, Long nhanVienId, Long visitId,
                           Long attemptId, Long chamCongId, String hanhDong, String maLyDo, String ghiChu,
                           Long nguoiXuLy) {
        em.createNativeQuery("""
                        update face_device_events
                           set status = :s, person_kind = cast(:k as varchar), customer_id = cast(:c as bigint),
                               employee_id = cast(:e as bigint), access_visit_id = cast(:v as bigint),
                               access_attempt_id = cast(:a as bigint), employee_attendance_id = cast(:cc as bigint),
                               attendance_action = cast(:hd as varchar), reason_code = cast(:ma as varchar),
                               error = cast(:loi as text), processed_at = now(), processed_by = cast(:nx as bigint)
                         where tenant_id = :t and id = :id""")
                .setParameter("s", status).setParameter("k", loai).setParameter("c", khachId)
                .setParameter("e", nhanVienId).setParameter("v", visitId).setParameter("a", attemptId)
                .setParameter("cc", chamCongId).setParameter("hd", hanhDong)
                .setParameter("ma", maLyDo == null ? null : ThietBiKhuonMatGhi.cat(maLyDo, 50))
                .setParameter("loi", ghiChu).setParameter("nx", nguoiXuLy)
                .setParameter("t", d.tenantId()).setParameter("id", d.id()).executeUpdate();
        return new KetQuaNhan(status, String.valueOf(d.id()), str(visitId), str(attemptId), str(chamCongId), maLyDo,
                ghiChu);
    }

    private KetQuaNhan ketQua(Dong d, String status) {
        Object[] r = (Object[]) em.createNativeQuery("""
                        select access_visit_id, access_attempt_id, employee_attendance_id, reason_code, error
                          from face_device_events where tenant_id = :t and id = :id""")
                .setParameter("t", d.tenantId()).setParameter("id", d.id()).getSingleResult();
        return new KetQuaNhan(status, String.valueOf(d.id()), str(r[0]), str(r[1]), str(r[2]), (String) r[3],
                (String) r[4]);
    }

    /**
     * Khoá chống lặp của lượt vào / phiên chấm công do máy tạo. Có giờ máy vì RecordID quay về 0 khi máy bị
     * reset. Xử lý lại cùng một sự kiện cho đúng lượt đã tạo, không tạo thêm.
     */
    static String khoaChongLap(String sn, String recordId, OffsetDateTime luc) {
        return "face:" + sn + ":" + recordId + ":" + luc.toEpochSecond();
    }

    private static String khoaChongLap(Dong d) {
        return khoaChongLap(d.sn(), d.recordId(), d.luc());
    }

    static String maThietBi(String model, String sn) {
        return (model == null ? "FACE" : model) + ":" + sn;
    }

    private static String maThietBi(Dong d) {
        return maThietBi(d.model(), d.sn());
    }

    private String khoaCuaLuot(long tenantId, long visitId) {
        List<?> ds = em.createNativeQuery("select idempotency_key from access_visits where tenant_id = :t and id = :v")
                .setParameter("t", tenantId).setParameter("v", visitId).getResultList();
        return ds.isEmpty() ? null : (String) ds.getFirst();
    }

    @SuppressWarnings("unchecked")
    private Set<Long> taiKhoanMay(long tenantId) {
        Set<Long> ra = new LinkedHashSet<>();
        for (Object o : em.createNativeQuery("select system_user_id from face_devices where tenant_id = :t")
                .setParameter("t", tenantId).getResultList()) {
            ra.add(((Number) o).longValue());
        }
        return ra;
    }

    private ZoneId muiGio(long tenantId, long branchId) {
        List<?> ds = em.createNativeQuery("select timezone from branches where tenant_id = :t and id = :b")
                .setParameter("t", tenantId).setParameter("b", branchId).getResultList();
        try {
            return ds.isEmpty() || ds.getFirst() == null ? VN : ZoneId.of((String) ds.getFirst());
        } catch (RuntimeException e) {
            return VN;
        }
    }

    private static String gio(OffsetDateTime t) {
        return t.atZoneSameInstant(VN).toLocalDateTime().withNano(0).toString().replace('T', ' ');
    }

    private static Long motSo(jakarta.persistence.Query q) {
        List<?> ds = q.getResultList();
        return ds.isEmpty() || ds.getFirst() == null ? null : ((Number) ds.getFirst()).longValue();
    }

    private static long lng(Object o) {
        return ((Number) o).longValue();
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static String nvl(String a, String b) {
        return a == null || a.isBlank() ? b : a;
    }

    static OffsetDateTime odt(Object o) {
        if (o == null) return null;
        if (o instanceof OffsetDateTime t) return t;
        if (o instanceof java.time.Instant i) return i.atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.sql.Timestamp ts) return ts.toInstant().atOffset(java.time.ZoneOffset.UTC);
        if (o instanceof java.time.ZonedDateTime z) return z.toOffsetDateTime();
        throw new IllegalStateException("Kiểu thời gian lạ: " + o.getClass());
    }
}
