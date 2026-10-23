package vn.vfl.crm.service.trial;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.trial.VeTraiNghiemDtos;
import vn.vfl.crm.entity.booking.Booking;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.trial.TrialPass;
import vn.vfl.crm.entity.trial.TrialPassUse;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.DonKhongHopDongService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Vé trải nghiệm nhiều loại (CRM-08, CHK-05, JOB-14 — QĐ9 họp 15/10/2026).
 *
 * <h2>Vòng đời (mục 6.17)</h2>
 * <pre>
 *  (cấp 0đ) ─────────────────────────────► active ──vào cửa / hoàn thành buổi thử──► used_up
 *  (bán có phí) ─► pending_payment ─thu đủ─► active ──quá hạn (JOB-14)───────────────► expired
 *                                            active / pending_payment ──hủy (chưa dùng)──► cancelled
 * </pre>
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Mỗi khách nhận tối đa {@code purchase_limit_per_customer} vé mỗi loại (RV-T21, mặc định 1);
 *       vé đã hủy không tính. Đếm sau khi khoá dòng khách, nên hai lần bấm đồng thời không cấp lố.</li>
 *   <li>Vé theo buổi: mỗi lần dùng trừ 1 buổi — nhưng vào cửa lại cùng ngày cùng CLB không trừ thêm
 *       (BR-80), và quét lại trong 30 phút báo {@code DUPLICATE_CHECKIN} (RV-T13).</li>
 *   <li>Vé theo ngày: tính từ ngày cấp, hoặc từ lần dùng đầu — khi đó hạn kích hoạt là
 *       {@code trial_valid_days} kể từ ngày cấp.</li>
 *   <li>Vé MBS vào cửa; vé PT / lớp dùng cho buổi thử có lịch, hoàn thành buổi thì trừ.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TrialPassService {

    static final String ROLE = "hasAnyRole('ADMIN','DIRECTOR','MANAGER')";
    /* Mã SRS 8.2 (MaQuyenSrs): mã cũ LEAD_CREATE / CRM_WRITE / ACCESS_CHECKIN được mở rộng sang các
       mã này ở AuthService, nên chỉ cần kiểm mã SRS. */
    static final String CAP = ROLE + " or hasAuthority('TRIAL_CREATE')";
    static final String VAO_CUA = CAP + " or hasAuthority('CHECKIN_PERFORM')";
    static final String READ = VAO_CUA + " or hasAuthority('LEAD_VIEW') or hasAuthority('LEAD_WORK')";

    private static final Duration CHONG_TRUNG = Duration.ofMinutes(30); // RV-T13
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @PersistenceContext
    private EntityManager em;

    private final DonKhongHopDongService don;
    private final AuditService auditService;

    /* ════════════════════════ Loại vé ════════════════════════ */

    /** Loại vé đang cấp / bán được, kèm số lần khách đã nhận nếu hỏi theo khách. */
    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<VeTraiNghiemDtos.LoaiVe> loaiVe(Long customerId, Long branchId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Query q = em.createNativeQuery(
                        "select p.id, p.name, v.trial_service, v.trial_mode, v.trial_units, v.trial_days, "
                        + "v.trial_day_basis, v.trial_valid_days, v.list_price_gross, "
                        + "coalesce(v.purchase_limit_per_customer, 1), v.id, "
                        + "(select count(*) from trial_passes tp where tp.tenant_id = p.tenant_id "
                        + "   and tp.product_id = p.id and tp.customer_id = :kh and tp.status <> 'cancelled'), "
                        + "v.tax_rate "
                        + "from products p join product_versions v on v.product_id = p.id and v.tenant_id = p.tenant_id "
                        + "where p.tenant_id = :t and p.product_type = 'trial_pass' and p.is_active "
                        + "and v.valid_from <= now() and (v.valid_to is null or v.valid_to > now()) "
                        + "and v.trial_service is not null "
                        + "order by p.name")
                .setParameter("t", tenantId).setParameter("kh", customerId == null ? -1L : customerId);
        List<VeTraiNghiemDtos.LoaiVe> ra = new ArrayList<>();
        for (Object row : q.getResultList()) {
            Object[] r = (Object[]) row;
            long versionId = ((Number) r[10]).longValue();
            List<String> clb = clbCuaVersion(versionId);
            if (branchId != null && !clb.isEmpty() && !clb.contains(String.valueOf(branchId))) continue;
            int gioiHan = ((Number) r[9]).intValue();
            int daNhan = ((Number) r[11]).intValue();
            ra.add(new VeTraiNghiemDtos.LoaiVe(String.valueOf(r[0]), (String) r[1], (String) r[2],
                    cachTinh((String) r[3]), intg(r[4]), intg(r[5]), tinhTu((String) r[6]), intg(r[7]),
                    /* QĐ1: niêm yết chưa VAT; loại vé hiện số khách trả cho một vé (đã cộng VAT). */
                    vnd(vn.vfl.crm.service.sales.pricing.ThueVat.tuChuaThue((BigDecimal) r[8],
                            r[12] == null ? BigDecimal.ZERO : (BigDecimal) r[12]).gross()), gioiHan,
                    customerId == null ? null : daNhan, customerId == null ? null : daNhan < gioiHan, clb));
        }
        return ra;
    }

    /* ════════════════════════ Cấp vé ════════════════════════ */

    /**
     * Cấp vé cho khách (CRM-08). Bên gọi (màn Lead) đã kiểm quyền và lead đang mở.
     * Vé 0đ có hiệu lực ngay; vé có phí sinh đơn kênh {@code pos} và chờ thu tiền.
     */
    @Transactional
    public TrialPass capVe(Lead lead, Long customerId, Long branchId, Long productId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Long userId = TenantContext.getCurrentUserId();
        // Khoá dòng khách: đếm-rồi-ghi phải tuần tự giữa hai lần bấm đồng thời.
        Customer kh = em.find(Customer.class, customerId, LockModeType.PESSIMISTIC_WRITE);
        if (kh == null || !kh.getTenant().getId().equals(tenantId)) throw ProblemException.notFound("Không tìm thấy khách.");

        ProductVersion pv = don.phienBanDangBan(productId, branchId, "trial_pass", "sanPhamId");
        if (pv.getTrialService() == null || pv.getTrialMode() == null) {
            throw new ProblemException(409, "Loại vé chưa cấu hình dịch vụ / cách tính.", null, "TRIAL_NOT_CONFIGURED");
        }
        int gioiHan = pv.getPurchaseLimitPerCustomer() == null ? 1 : pv.getPurchaseLimitPerCustomer();
        Long daNhan = em.createQuery("select count(t) from TrialPass t where t.tenantId = :t "
                        + "and t.customerId = :kh and t.productId = :p and t.status <> 'cancelled'", Long.class)
                .setParameter("t", tenantId).setParameter("kh", customerId).setParameter("p", productId)
                .getSingleResult();
        if (daNhan >= gioiHan) {
            throw new ProblemException(409, "Khách đã nhận đủ " + gioiHan + " lần loại vé \""
                    + pv.getProduct().getName() + "\".", null, "TRIAL_NOT_ELIGIBLE");
        }

        BigDecimal gia = pv.getListPriceGross().setScale(2, RoundingMode.HALF_UP);
        OffsetDateTime now = OffsetDateTime.now();
        TrialPass ve = TrialPass.builder()
                .tenantId(tenantId)
                .code("TMP-" + UUID.randomUUID().toString().substring(0, 12))
                .productId(productId)
                .productVersionId(pv.getId())
                .customerId(customerId)
                .leadId(lead == null ? null : lead.getId())
                .branchId(branchId)
                .service(pv.getTrialService())
                .mode(pv.getTrialMode())
                .unitsTotal("sessions".equals(pv.getTrialMode()) ? pv.getTrialUnits() : null)
                .unitsUsed(0)
                .daysTotal("days".equals(pv.getTrialMode()) ? pv.getTrialDays() : null)
                .dayBasis("days".equals(pv.getTrialMode()) ? pv.getTrialDayBasis() : null)
                .priceGross(gia)
                .issuedAt(now)
                .issuedBy(userId)
                .build();

        if (gia.signum() > 0) {
            Order o = don.taoDon(branchId, customerId, lead, DonKhongHopDongService.KIND_SALE, null,
                    "Vé trải nghiệm " + pv.getProduct().getName(), List.of(new DonKhongHopDongService.Dong(pv, 1)));
            OrderItem dong = don.dongCua(o.getId()).get(0);
            /* QĐ1: niêm yết của vé là giá chưa VAT; giá ghi trên vé là số khách trả (đã cộng VAT). */
            ve.setPriceGross(dong.getGrossAmount());
            ve.setOrderId(o.getId());
            ve.setOrderItemId(dong.getId());
            ve.setStatus("pending_payment");
        } else {
            ve.setStatus("active");
            ve.setValidTo(hanKhiKichHoat(pv, now));
        }
        em.persist(ve);
        em.flush();
        ve.setCode(String.format("TRV-%05d", ve.getId()));
        auditService.log("TrialPass", ve.getId(), "ISSUE", null,
                Map.of("product", productId, "customer", customerId, "price", gia), branchId);
        return ve;
    }

    /** Vé có phí: đơn thu đủ thì vé chuyển Còn hiệu lực, hạn tính từ lúc kích hoạt. */
    @EventListener
    @Transactional
    public void khiDonDaThuDu(DonKhongHopDongService.DonDaThuDu ev) {
        List<TrialPass> ves = em.createQuery("select t from TrialPass t where t.tenantId = :t and t.orderId = :o "
                        + "and t.status = 'pending_payment'", TrialPass.class)
                .setParameter("t", ev.tenantId()).setParameter("o", ev.orderId())
                .setLockMode(LockModeType.PESSIMISTIC_WRITE).getResultList();
        OffsetDateTime now = OffsetDateTime.now();
        for (TrialPass ve : ves) {
            ProductVersion pv = em.find(ProductVersion.class, ve.getProductVersionId());
            ve.setStatus("active");
            ve.setValidTo(hanKhiKichHoat(pv, now));
            auditService.log("TrialPass", ve.getId(), "ACTIVATE", "pending_payment", "active", ve.getBranchId());
        }
    }

    /** Hạn ban đầu: vé theo ngày tính từ ngày cấp → +N ngày; còn lại → hạn dùng từ ngày cấp. */
    private static OffsetDateTime hanKhiKichHoat(ProductVersion pv, OffsetDateTime tu) {
        if ("days".equals(pv.getTrialMode()) && "issue".equals(pv.getTrialDayBasis())) {
            return tu.plusDays(pv.getTrialDays());
        }
        return pv.getTrialValidDays() == null ? null : tu.plusDays(pv.getTrialValidDays());
    }

    /* ════════════════════════ Vào cửa (CHK-05) ════════════════════════ */

    @Transactional
    @PreAuthorize(VAO_CUA)
    public VeTraiNghiemDtos.KetQuaVaoCua vaoCua(Long veId, Long branchId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        TrialPass ve = khoa(veId);
        Branch clb = clb(branchId);
        if (!"mbs".equals(ve.getService())) {
            throw new ProblemException(409, "Vé PT / lớp dùng để đặt buổi thử có lịch, không quét vào cửa.",
                    null, "TRIAL_WRONG_SERVICE");
        }
        kiemDungDuoc(ve, clb.getId());

        OffsetDateTime now = OffsetDateTime.now();
        List<TrialPassUse> truoc = em.createQuery("select u from TrialPassUse u where u.tenantId = :t "
                        + "and u.trialPassId = :v and u.branchId = :b and u.useKind = 'checkin' order by u.usedAt desc",
                        TrialPassUse.class)
                .setParameter("t", tenantId).setParameter("v", ve.getId()).setParameter("b", clb.getId())
                .getResultList();
        if (!truoc.isEmpty() && Duration.between(truoc.get(0).getUsedAt(), now).compareTo(CHONG_TRUNG) < 0) {
            throw new ProblemException(409, "Khách vừa vào cửa lúc " + gio(truoc.get(0).getUsedAt())
                    + " — không tạo lượt mới.", null, "DUPLICATE_CHECKIN");
        }
        ZoneId zone = zone(clb);
        boolean vaoLai = truoc.stream().anyMatch(u -> u.getUsedAt().atZoneSameInstant(zone).toLocalDate()
                .equals(now.atZoneSameInstant(zone).toLocalDate()));
        int tru = "sessions".equals(ve.getMode()) && !vaoLai ? 1 : 0;
        dung(ve, clb.getId(), "checkin", null, tru, now);
        auditService.log("TrialPass", ve.getId(), "CHECKIN", null, Map.of("branch", clb.getId(), "units", tru), clb.getId());
        return new VeTraiNghiemDtos.KetQuaVaoCua(view(ve.getId()), tru, vaoLai);
    }

    /**
     * Vào cửa bằng vé từ màn check-in tại quầy (đợt D). Bên gọi ({@code CheckInQuayService}) đã kiểm
     * CHECKIN_PERFORM tại CLB, đã chọn vé theo thứ tự CHK-02 (vé MBS, dùng được tại CLB này) và đã
     * chặn quét lại trong 30 phút trên mọi lượt vào của khách — ở đây chỉ còn trừ buổi theo BR-80.
     *
     * @return số buổi đã trừ: 0 khi vào lại trong ngày tại CLB đó hoặc vé theo thời hạn
     */
    @Transactional
    public int dungVaoCuaTaiQuay(Long veId, Long branchId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        TrialPass ve = khoa(veId);
        Branch clb = clb(branchId);
        kiemDungDuoc(ve, clb.getId());
        OffsetDateTime now = OffsetDateTime.now();
        ZoneId zone = zone(clb);
        boolean vaoLai = em.createQuery("select u.usedAt from TrialPassUse u where u.tenantId = :t "
                        + "and u.trialPassId = :v and u.branchId = :b and u.useKind = 'checkin'", OffsetDateTime.class)
                .setParameter("t", tenantId).setParameter("v", ve.getId()).setParameter("b", clb.getId())
                .getResultStream().anyMatch(luc -> luc.atZoneSameInstant(zone).toLocalDate()
                        .equals(now.atZoneSameInstant(zone).toLocalDate()));
        int tru = "sessions".equals(ve.getMode()) && !vaoLai ? 1 : 0;
        dung(ve, clb.getId(), "checkin", null, tru, now);
        auditService.log("TrialPass", ve.getId(), "CHECKIN", null, Map.of("branch", clb.getId(), "units", tru), clb.getId());
        return tru;
    }

    /* ════════════════════════ Buổi thử có lịch (vé PT / lớp) ════════════════════════ */

    /**
     * Kiểm vé trước khi đặt buổi thử: đúng khách, đúng dịch vụ, còn dùng được.
     * {@code loaiBuoi} là loại tập thử của màn Lead: {@code pt} hoặc {@code club}.
     */
    @Transactional
    public TrialPass kiemVeChoBuoiThu(Long veId, Long customerId, String loaiBuoi, Long branchId) {
        TrialPass ve = khoa(veId);
        if (!Objects.equals(ve.getCustomerId(), customerId)) {
            throw ProblemException.field(400, "Vé không thuộc khách này.", "veTraiNghiemId", "Vé không thuộc khách này.");
        }
        boolean hop = "pt".equals(loaiBuoi) ? "pt".equals(ve.getService()) : !"pt".equals(ve.getService());
        if (!hop) {
            throw ProblemException.field(400, "Vé không dùng cho loại buổi này.", "veTraiNghiemId",
                    "pt".equals(loaiBuoi) ? "Chọn vé PT." : "Chọn vé MBS hoặc lớp.");
        }
        kiemDungDuoc(ve, branchId);
        return ve;
    }

    /** Hoàn thành buổi thử có gắn vé: trừ 1 buổi (vé theo buổi). Mỗi buổi chỉ trừ một lần. */
    @Transactional
    public void dungChoBuoiThu(Booking booking, Long branchId) {
        if (booking.getTrialPassId() == null) return;
        Long tenantId = TenantContext.getCurrentTenantId();
        Long daCo = em.createQuery("select count(u) from TrialPassUse u where u.tenantId = :t and u.bookingId = :b",
                        Long.class)
                .setParameter("t", tenantId).setParameter("b", booking.getId()).getSingleResult();
        if (daCo > 0) return;
        TrialPass ve = khoa(booking.getTrialPassId());
        try {
            kiemDungDuoc(ve, null);
        } catch (ProblemException e) {
            // Buổi đã diễn ra: ghi kết quả buổi không được hỏng vì vé vừa hết hạn trong lúc chờ.
            log.info("Vé {} không trừ được cho buổi thử {}: {}", ve.getCode(), booking.getId(), e.getMessage());
            return;
        }
        dung(ve, branchId, "session", booking.getId(), "sessions".equals(ve.getMode()) ? 1 : 0, OffsetDateTime.now());
    }

    private void dung(TrialPass ve, Long branchId, String kind, Long bookingId, int tru, OffsetDateTime now) {
        if (ve.getFirstUsedAt() == null) {
            ve.setFirstUsedAt(now);
            if ("days".equals(ve.getMode()) && "first_use".equals(ve.getDayBasis())) {
                ve.setValidTo(now.plusDays(ve.getDaysTotal()));
            }
        }
        if (tru > 0) {
            ve.setUnitsUsed(ve.getUnitsUsed() + tru);
            if (ve.getUnitsTotal() != null && ve.getUnitsUsed() >= ve.getUnitsTotal()) {
                ve.setStatus("used_up");
                ve.setUsedUpAt(now);
            }
        }
        em.persist(TrialPassUse.builder()
                .tenantId(ve.getTenantId())
                .trialPassId(ve.getId())
                .branchId(branchId)
                .useKind(kind)
                .bookingId(bookingId)
                .unitsDeducted(tru)
                .usedAt(now)
                .usedBy(TenantContext.getCurrentUserId())
                .build());
        em.flush();
    }

    /** Ném lỗi có mã nếu vé không dùng được lúc này (tại CLB {@code branchId}, nếu có). */
    private void kiemDungDuoc(TrialPass ve, Long branchId) {
        OffsetDateTime now = OffsetDateTime.now();
        if ("active".equals(ve.getStatus()) && ve.getValidTo() != null && !now.isBefore(ve.getValidTo())) {
            // Job chưa kịp chạy: đóng ngay tại chỗ, không để vé quá hạn còn dùng được.
            ve.setStatus("expired");
            ve.setExpiredAt(now);
            em.flush();
        }
        switch (ve.getStatus()) {
            case "pending_payment" -> throw new ProblemException(409,
                    "Vé có phí chưa thu đủ tiền.", null, "TRIAL_NOT_PAID");
            case "used_up" -> throw new ProblemException(409, "Vé đã dùng hết số buổi.", null, "TRIAL_USED_UP");
            case "expired" -> throw new ProblemException(409, "Vé đã hết hạn.", null, "TRIAL_EXPIRED");
            case "cancelled" -> throw new ProblemException(409, "Vé đã hủy.", null, "TRIAL_CANCELLED");
            default -> { }
        }
        /* CLB dùng được: CLB cấp vé, cộng các CLB trong phạm vi của loại vé. Loại vé không giới
           hạn CLB thì chỉ CLB cấp — CHK-03 "mặc định chỉ CLB bán". */
        if (branchId != null && !branchId.equals(ve.getBranchId())
                && !clbCuaVersion(ve.getProductVersionId()).contains(String.valueOf(branchId))) {
            throw new ProblemException(409, "Vé không dùng được tại CLB này.", null, "WRONG_CLUB");
        }
    }

    /* ════════════════════════ Hủy, thu tiền ════════════════════════ */

    @Transactional
    @PreAuthorize(CAP)
    public VeTraiNghiemDtos.Ve huy(Long veId, String lyDo) {
        String ly = lyDo == null ? null : lyDo.trim();
        if (ly == null || ly.isEmpty()) throw ProblemException.field(400, "Nhập lý do hủy.", "lyDo", "Nhập lý do hủy.");
        TrialPass ve = khoa(veId);
        if ("cancelled".equals(ve.getStatus())) return view(veId);
        if (ve.getFirstUsedAt() != null || ve.getUnitsUsed() > 0) {
            throw new ProblemException(409, "Vé đã dùng — không hủy được.", null, "TRIAL_ALREADY_USED");
        }
        if (ve.getOrderId() != null) {
            Order o = em.find(Order.class, ve.getOrderId());
            if (don.daThu(o.getId()).signum() > 0) {
                throw new ProblemException(409, "Vé đã thu tiền — làm hoàn tiền (PAY-09) trước khi hủy.",
                        null, "TRIAL_PAID");
            }
            if (!"cancelled".equals(o.getStatus())) don.huyDonChuaThu(o, "Hủy vé " + ve.getCode() + ": " + ly);
        }
        String tu = ve.getStatus();
        ve.setStatus("cancelled");
        ve.setCancelledAt(OffsetDateTime.now());
        ve.setCancelledBy(TenantContext.getCurrentUserId());
        ve.setCancelReason(ly);
        em.flush();
        auditService.log("TrialPass", ve.getId(), "CANCEL", tu, "cancelled", ve.getBranchId());
        return view(veId);
    }

    @Transactional
    @PreAuthorize(CAP + " or hasAuthority('PAYMENT_CONFIRM')")
    public VeTraiNghiemDtos.Ve thuTien(Long veId, String phuongThuc, String maThamChieu, String idempotencyKey) {
        TrialPass ve = tim(veId);
        if (ve.getOrderId() == null) {
            throw new ProblemException(409, "Vé 0đ không cần thu tiền.", null, "TRIAL_FREE");
        }
        if (!"pending_payment".equals(ve.getStatus()) && (idempotencyKey == null || idempotencyKey.isBlank())) {
            throw new ProblemException(409, "Vé đã thu đủ.", null, "ORDER_ALREADY_PAID");
        }
        don.thuTien(ve.getOrderId(), phuongThuc, null, maThamChieu, "Vé trải nghiệm " + ve.getCode(), idempotencyKey);
        em.flush();
        em.refresh(ve);
        return view(veId);
    }

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public VeTraiNghiemDtos.Ve chiTiet(Long veId) {
        tim(veId);
        return view(veId);
    }

    /** Mọi vé của một khách, mới nhất trước. */
    @Transactional(readOnly = true)
    public List<VeTraiNghiemDtos.Ve> cuaKhach(Long customerId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        List<Long> ids = em.createQuery("select t.id from TrialPass t where t.tenantId = :t and t.customerId = :kh "
                        + "order by t.id desc", Long.class)
                .setParameter("t", tenantId).setParameter("kh", customerId).getResultList();
        List<VeTraiNghiemDtos.Ve> ra = new ArrayList<>();
        for (Long id : ids) ra.add(view(id));
        return ra;
    }

    @Transactional(readOnly = true)
    @PreAuthorize(READ)
    public List<VeTraiNghiemDtos.Ve> cuaKhachCoQuyen(Long customerId) {
        return cuaKhach(customerId);
    }

    public VeTraiNghiemDtos.Ve view(Long veId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Object[] r = (Object[]) em.createNativeQuery(
                        "select t.id, t.code, t.product_id, p.name, t.service, t.mode, t.units_total, t.units_used, "
                        + "t.days_total, t.day_basis, t.status, t.customer_id, t.lead_id, t.branch_id, b.name, "
                        + f("t.issued_at") + ", coalesce(e.full_name, u.login), " + f("t.valid_to") + ", "
                        + f("t.first_used_at") + ", t.price_gross, t.order_id, o.order_no, t.cancel_reason "
                        + "from trial_passes t join products p on p.id = t.product_id "
                        + "join branches b on b.id = t.branch_id "
                        + "left join users u on u.id = t.issued_by left join employees e on e.id = u.employee_id "
                        + "left join orders o on o.id = t.order_id "
                        + "where t.tenant_id = :t and t.id = :v")
                .setParameter("t", tenantId).setParameter("v", veId).getSingleResult();
        Query qu = em.createNativeQuery("select " + f("u.used_at") + ", u.use_kind, b.name, u.units_deducted "
                        + "from trial_pass_uses u join branches b on b.id = u.branch_id "
                        + "where u.tenant_id = :t and u.trial_pass_id = :v order by u.used_at desc")
                .setParameter("t", tenantId).setParameter("v", veId);
        List<VeTraiNghiemDtos.LuotDung> lichSu = new ArrayList<>();
        for (Object row : qu.getResultList()) {
            Object[] x = (Object[]) row;
            lichSu.add(new VeTraiNghiemDtos.LuotDung((String) x[0], "checkin".equals(x[1]) ? "vao-cua" : "buoi-thu",
                    (String) x[2], ((Number) x[3]).intValue()));
        }
        Integer tong = intg(r[6]);
        int daDung = ((Number) r[7]).intValue();
        long conPhaiThu = r[20] == null ? 0
                : Math.max(0, vnd(don.tongPhaiThu(((Number) r[20]).longValue()))
                        - vnd(don.daThu(((Number) r[20]).longValue())));
        return new VeTraiNghiemDtos.Ve(String.valueOf(r[0]), (String) r[1], String.valueOf(r[2]), (String) r[3],
                (String) r[4], cachTinh((String) r[5]), tong, daDung, tong == null ? null : Math.max(0, tong - daDung),
                intg(r[8]), tinhTu((String) r[9]), trangThai((String) r[10]), String.valueOf(r[11]),
                r[12] == null ? null : String.valueOf(r[12]), String.valueOf(r[13]), (String) r[14],
                (String) r[15], (String) r[16], (String) r[17], (String) r[18], vnd((BigDecimal) r[19]),
                r[20] == null ? null : String.valueOf(r[20]), (String) r[21], conPhaiThu, (String) r[22], lichSu);
    }

    /* ════════════════════════ Nội bộ ════════════════════════ */

    private TrialPass tim(Long veId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        TrialPass ve = em.find(TrialPass.class, veId);
        if (ve == null || !ve.getTenantId().equals(tenantId)) throw ProblemException.notFound("Không tìm thấy vé trải nghiệm.");
        return ve;
    }

    private TrialPass khoa(Long veId) {
        TrialPass ve = tim(veId);
        em.lock(ve, LockModeType.PESSIMISTIC_WRITE);
        em.refresh(ve);
        return ve;
    }

    private Branch clb(Long branchId) {
        if (branchId == null) throw ProblemException.field(400, "Chọn CLB.", "locationId", "Chọn CLB.");
        return em.createQuery("select b from Branch b where b.id = :id and b.tenant.id = :t", Branch.class)
                .setParameter("id", branchId).setParameter("t", TenantContext.getCurrentTenantId())
                .getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, "CLB không tồn tại.", "locationId", "CLB không tồn tại."));
    }

    private List<String> clbCuaVersion(Long versionId) {
        List<Long> ids = em.createQuery("select a.branch.id from PlanBranchAccess a where a.productVersion.id = :v",
                        Long.class)
                .setParameter("v", versionId).getResultList();
        return ids.stream().map(String::valueOf).toList();
    }

    private static ZoneId zone(Branch b) {
        try {
            return b.getTimezone() == null ? VN : ZoneId.of(b.getTimezone());
        } catch (RuntimeException e) {
            return VN;
        }
    }

    private static String gio(OffsetDateTime t) {
        return t.atZoneSameInstant(VN).toLocalTime().withSecond(0).withNano(0).toString();
    }

    private static String f(String col) {
        return "to_char(" + col + " at time zone 'Asia/Ho_Chi_Minh','YYYY-MM-DD HH24:MI')";
    }

    private static final Map<String, String> TRANG_THAI = new HashMap<>(Map.of(
            "pending_payment", "cho-thu-tien", "active", "con-hieu-luc", "used_up", "da-dung-het",
            "expired", "het-han", "cancelled", "da-huy"));

    static String trangThai(String db) {
        return TRANG_THAI.getOrDefault(db, db);
    }

    static String cachTinh(String db) {
        return db == null ? null : "sessions".equals(db) ? "theo-buoi" : "theo-ngay";
    }

    static String tinhTu(String db) {
        return db == null ? null : "first_use".equals(db) ? "lan-dau" : "ngay-cap";
    }

    private static Integer intg(Object o) {
        return o == null ? null : ((Number) o).intValue();
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0L : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }
}
