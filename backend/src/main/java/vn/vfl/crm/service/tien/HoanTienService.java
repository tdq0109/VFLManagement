package vn.vfl.crm.service.tien;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.dto.common.Paged;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.tien.TienViews;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.entity.tien.RefundRequest;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.repository.RefundRequestRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.crm.lead.LeadFlow;
import vn.vfl.crm.service.pos.CaThuNganService;
import vn.vfl.crm.service.pos.GanCaThuNgan;
import vn.vfl.crm.service.thamso.ThamSoTien;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Yêu cầu hoàn tiền có duyệt + chi tiền (phiếu chi gắn ca) — SRS PAY-09 (AC-031/032/033), PAY-19,
 * MEM-10 / PTP-09 (phần tiền), RV-T26b. Việc 14 + 15 đợt C.
 *
 * <h2>Luồng</h2>
 * <pre>
 *   requested ──KTT duyệt──▶ approved ──Thu ngân chi──▶ paid
 *       │          └─(số tiền &gt; ngưỡng RV-T26b)─▶ chief_approved ──BĐH duyệt──▶ approved
 *       ├──người duyệt bậc hiện tại từ chối (có ghi chú)──▶ rejected
 *       └──người lập rút (trước approved)──▶ cancelled
 * </pre>
 *
 * <h2>Luật</h2>
 * <ul>
 *   <li>Lý do: {@code huy-goi} phải gắn MỘT yêu cầu huỷ gói ({@code membership_change_requests}
 *       {@code request_type='cancellation'}) ĐÃ ÁP DỤNG của một gói thuộc chính đơn này; lý do nào khác
 *       ngoài "thu nhầm" mà không gắn huỷ gói → {@code REFUND_NEEDS_CANCELLATION} (AC-031). "Trả thừa"
 *       chỉ do hệ thống lập lúc thu ({@link #lapTraThua}).</li>
 *   <li>Số tiền do người lập NHẬP — hệ thống không tự tính (PAY-09, G5); chỉ chặn trần: số tiền ≤ phiếu gốc
 *       − đã hoàn (phiếu chi) − đang chờ hoàn (requested / chief_approved / approved) của phiếu gốc →
 *       {@code REFUND_EXCEEDS_BALANCE}. Một yêu cầu gắn đúng một khoản thu gốc (G6).</li>
 *   <li>Không ai tự duyệt ở bất kỳ bậc nào ({@code SELF_APPROVAL_NOT_ALLOWED}, AC-033; CHECK
 *       {@code ck_rr_four_eyes} chặn ở DB); cùng một người không duyệt cả hai bậc dù có cả hai mã.</li>
 *   <li>Chi chỉ từ {@code approved} và đúng một lần (AC-032). Huỷ gói / thu nhầm: một phiếu chi
 *       ({@code payments.direction='refund'}, số {@code PC-%05d} theo công ty), tiền mặt BẮT BUỘC vào ca
 *       đang mở của CLB (két chi tiền ra), chuyển khoản / thẻ phải có mã giao dịch. Trả thừa: KHÔNG lập
 *       phiếu chi — phần dư chưa từng vào sổ (G3) — chỉ ghi người chi + mã giao dịch.</li>
 * </ul>
 *
 * <p>Quyền theo CLB của đơn: REFUND_REQUEST (Quản lý CLB), REFUND_APPROVE (Kế toán trưởng),
 * REFUND_APPROVE_EXEC (Ban điều hành), REFUND_PAY (Thu ngân / Kế toán). Không dùng {@code @PreAuthorize}.
 */
@Service
public class HoanTienService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    static final Map<String, String> LY_DO_VAO = Map.of(
            "huy-goi", TuVungDotC.LY_DO_HUY_GOI, "thu-nham", TuVungDotC.LY_DO_THU_NHAM,
            "tra-thua", TuVungDotC.LY_DO_TRA_THUA);
    static final Map<String, String> PHUONG_THUC_VAO = Map.of(
            "tien-mat", "cash", "chuyen-khoan", "bank_transfer", "the", "card", "khac", "other");
    static final Map<String, List<String>> TRANG_THAI_VAO = Map.of(
            "cho-duyet", List.of(TuVungDotC.HOAN_REQUESTED),
            "cho-bdh-duyet", List.of(TuVungDotC.HOAN_CHIEF_APPROVED),
            "da-duyet", List.of(TuVungDotC.HOAN_APPROVED),
            "da-chi", List.of(TuVungDotC.HOAN_PAID),
            "tu-choi", List.of(TuVungDotC.HOAN_REJECTED),
            "da-huy", List.of(TuVungDotC.HOAN_CANCELLED),
            "dang-mo", List.of(TuVungDotC.HOAN_REQUESTED, TuVungDotC.HOAN_CHIEF_APPROVED, TuVungDotC.HOAN_APPROVED));
    /** Trạng thái còn "giữ chỗ" trên phiếu gốc (chưa chi, chưa đóng). */
    static final List<String> DANG_CHO = List.of(TuVungDotC.HOAN_REQUESTED, TuVungDotC.HOAN_CHIEF_APPROVED,
            TuVungDotC.HOAN_APPROVED);

    static final Set<String> QUYEN_HOAN = Set.of(MaQuyenSrs.REFUND_REQUEST, MaQuyenSrs.REFUND_APPROVE,
            MaQuyenSrs.REFUND_APPROVE_EXEC, MaQuyenSrs.REFUND_PAY);
    /** Xem trạng thái hoàn của MỘT yêu cầu huỷ gói (màn Hội viên của c_goi). */
    static final Set<String> QUYEN_XEM_THEO_HUY_GOI = Set.of("PACKAGE_CHANGE_REQUEST", "PACKAGE_CHANGE_APPROVE",
            "PACKAGE_CHANGE_APPLY");

    private static final long TIEN_TOI_DA = 10_000_000_000L;

    @PersistenceContext
    private EntityManager em;

    private final RefundRequestRepository refundRepository;
    private final PaymentRepository paymentRepository;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final ThamSoTien thamSoTien;
    private final GanCaThuNgan ganCa;

    public HoanTienService(RefundRequestRepository refundRepository, PaymentRepository paymentRepository,
                           PermissionEvaluator permissionEvaluator, AuditService auditService,
                           ThamSoTien thamSoTien, GanCaThuNgan ganCa) {
        this.refundRepository = refundRepository;
        this.paymentRepository = paymentRepository;
        this.permissionEvaluator = permissionEvaluator;
        this.auditService = auditService;
        this.thamSoTien = thamSoTien;
        this.ganCa = ganCa;
    }

    /* ════════════════════════ Lập ════════════════════════ */

    @Transactional
    public TienViews.YeuCauHoan lap(TienViews.LapYeuCauHoan in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        long t = p.getActiveTenantId();
        if (in == null) throw ProblemException.badRequest("Thiếu dữ liệu yêu cầu hoàn.");

        Long orderId = LeadFlow.parseIdOrNull(in.orderId());
        if (orderId == null) throw ProblemException.field(400, "Chọn đơn / hợp đồng.", "orderId", "Chọn đơn / hợp đồng.");
        Object[] don = motDong(em.createNativeQuery("select id, branch_id from orders where tenant_id = :t and id = :o")
                .setParameter("t", t).setParameter("o", orderId), "Không tìm thấy đơn.");
        long branch = ((Number) don[1]).longValue();
        permissionEvaluator.requirePermission(p, MaQuyenSrs.REFUND_REQUEST, branch);

        String key = LeadFlow.trimToNull(in.idempotencyKey());
        if (key != null && key.length() > 150) key = key.substring(0, 150);
        if (key != null) {
            RefundRequest cu = refundRepository.findByTenantIdAndIdempotencyKey(t, key).orElse(null);
            if (cu != null) {
                boolean khop = cu.getOrderId() == orderId.longValue() && in.soTien() != null
                        && cu.getAmount().compareTo(BigDecimal.valueOf(in.soTien())) == 0;
                if (!khop) throw new ProblemException(409, "Khoá chống lặp đã dùng cho một yêu cầu hoàn khác nội dung.",
                        null, "IDEMPOTENCY_CONFLICT");
                return chiTiet(p, cu.getId());
            }
        }

        String lyDoFe = LeadFlow.trimToNull(in.lyDo());
        String lyDo = lyDoFe == null ? null : LY_DO_VAO.get(lyDoFe);
        String ghiChu = LeadFlow.trimToNull(in.ghiChu());
        Long changeRequestId = LeadFlow.parseIdOrNull(in.changeRequestId());
        Long membershipId = null;

        if (TuVungDotC.LY_DO_TRA_THUA.equals(lyDo)) {
            throw ProblemException.field(400, "Yêu cầu hoàn trả thừa do hệ thống tự lập khi thu tiền.", "lyDo",
                    "Chọn huỷ gói hoặc thu nhầm.");
        }
        if (TuVungDotC.LY_DO_THU_NHAM.equals(lyDo)) {
            if (ghiChu == null) {
                throw new ProblemException(400, "Ghi rõ lý do thu nhầm.",
                        Map.of("ghiChu", List.of("Ghi rõ lý do thu nhầm.")), "REASON_REQUIRED");
            }
        } else {
            /* AC-031: mọi lý do không phải "thu nhầm" đều phải gắn một giao dịch huỷ gói ĐÃ áp dụng. */
            if (changeRequestId == null) {
                throw new ProblemException(409, "Hoàn tiền phải gắn với một giao dịch huỷ gói đã áp dụng "
                        + "(hoặc lý do thu nhầm).", null, "REFUND_NEEDS_CANCELLATION");
            }
            List<?> huy = em.createNativeQuery("""
                            select r.membership_id from membership_change_requests r
                              join memberships m on m.tenant_id = r.tenant_id and m.id = r.membership_id
                              join order_items oi on oi.tenant_id = m.tenant_id and oi.id = m.order_item_id
                             where r.tenant_id = :t and r.id = :r and r.request_type = 'cancellation'
                               and r.status = 'applied' and oi.order_id = :o
                            """)
                    .setParameter("t", t).setParameter("r", changeRequestId).setParameter("o", orderId)
                    .getResultList();
            if (huy.isEmpty()) {
                throw new ProblemException(409, "Gói chưa có giao dịch huỷ đã áp dụng thuộc đơn này — chưa lập "
                        + "được yêu cầu hoàn huỷ gói.", null, "REFUND_NEEDS_CANCELLATION");
            }
            lyDo = TuVungDotC.LY_DO_HUY_GOI;
            membershipId = ((Number) huy.getFirst()).longValue();
            Long mIn = LeadFlow.parseIdOrNull(in.membershipId());
            if (mIn != null && mIn != membershipId.longValue()) {
                throw ProblemException.field(400, "Gói không khớp yêu cầu huỷ.", "membershipId",
                        "Gói không khớp yêu cầu huỷ đã chọn.");
            }
        }

        Long gocId = LeadFlow.parseIdOrNull(in.phieuThuGocId());
        if (gocId == null) throw ProblemException.field(400, "Chọn khoản thu gốc.", "phieuThuGocId", "Chọn khoản thu gốc.");
        /* Khoá phiếu gốc: hai yêu cầu lập song song trên cùng phiếu không cùng lọt trần. */
        List<?> gocRows = em.createNativeQuery("""
                        select id, amount, method, receipt_no from payments
                         where tenant_id = :t and id = :p and order_id = :o and direction = 'receipt' and status = 'confirmed'
                           for update
                        """)
                .setParameter("t", t).setParameter("p", gocId).setParameter("o", orderId).getResultList();
        if (gocRows.isEmpty()) {
            throw ProblemException.field(400, "Khoản thu gốc phải là phiếu thu đã xác nhận của đơn này.",
                    "phieuThuGocId", "Chọn một phiếu thu đã xác nhận của đơn này.");
        }
        Object[] goc = (Object[]) gocRows.getFirst();

        if (in.soTien() == null || in.soTien() <= 0 || in.soTien() > TIEN_TOI_DA) {
            throw ProblemException.field(400, "Nhập số tiền hoàn lớn hơn 0.", "soTien", "Nhập số tiền hoàn lớn hơn 0.");
        }
        BigDecimal soTien = BigDecimal.valueOf(in.soTien()).setScale(2, RoundingMode.UNNECESSARY);
        long con = conHoanDuoc(t, gocId, (BigDecimal) goc[1]);
        if (soTien.compareTo(BigDecimal.valueOf(con)) > 0) {
            throw new ProblemException(409, "Số tiền hoàn vượt số còn hoàn được của phiếu " + goc[3] + " ("
                    + con + " đ).", Map.of("soTien", List.of("Còn hoàn được tối đa " + con + " đ.")),
                    "REFUND_EXCEEDS_BALANCE");
        }

        String phuongThuc = LeadFlow.trimToNull(in.phuongThuc()) == null ? (String) goc[2]
                : PHUONG_THUC_VAO.get(in.phuongThuc().trim());
        if (phuongThuc == null) {
            throw ProblemException.field(400, "Phương thức hoàn không hợp lệ.", "phuongThuc",
                    "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }

        String lyDoChu = TuVungDotC.LY_DO_HUY_GOI.equals(lyDo)
                ? "Hoàn tiền huỷ gói (yêu cầu huỷ #" + changeRequestId + ")" + (ghiChu == null ? "" : ": " + ghiChu)
                : "Thu nhầm: " + ghiChu;

        boolean canBdh = soTien.compareTo(thamSoTien.nguongHoanCanBanDieuHanh(t)) > 0;
        RefundRequest rr = refundRepository.save(RefundRequest.builder()
                .tenantId(t)
                .branchId(branch)
                .orderId(orderId)
                .originalPaymentId(gocId)
                .reasonCode(lyDo)
                .membershipChangeRequestId(TuVungDotC.LY_DO_HUY_GOI.equals(lyDo) ? changeRequestId : null)
                .membershipId(membershipId)
                .amount(soTien)
                .method(phuongThuc)
                .reason(lyDoChu)
                .status(TuVungDotC.HOAN_REQUESTED)
                .execRequired(canBdh)
                .requestedBy(p.getUserId())
                .idempotencyKey(key)
                .build());
        flush();
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("lyDo", lyDo);
        sau.put("soTien", soTien.toPlainString());
        sau.put("phieuGoc", goc[3]);
        sau.put("canBdh", canBdh);
        if (changeRequestId != null) sau.put("yeuCauHuy", changeRequestId);
        auditService.log("RefundRequest", rr.getId(), "REFUND_REQUEST", null, sau, branch);
        return chiTiet(p, rr.getId());
    }

    /**
     * PAY-19 — phần khách trả thừa (chuyển khoản / thẻ) của phiếu vừa lập thành yêu cầu hoàn
     * {@code tra_thua}. Gọi từ {@link ThuThuaService#sauKhiGhiPhieu}, trong transaction lập phiếu; người
     * lập là người thu phiếu. Không kiểm quyền REFUND_REQUEST: đây là hệ quả bắt buộc của việc thu, không
     * phải một đề nghị. Gọi lại cho cùng phiếu không lập thêm.
     */
    public RefundRequest lapTraThua(Payment phieu, BigDecimal phanDu, String method) {
        Long t = phieu.getTenant().getId();
        String key = "tra-thua:" + phieu.getId();
        RefundRequest cu = refundRepository.findByTenantIdAndIdempotencyKey(t, key).orElse(null);
        if (cu != null) return cu;
        Order o = phieu.getOrder();
        long branch = o.getBranch().getId();
        BigDecimal du = phanDu.setScale(2, RoundingMode.HALF_UP);
        String lyDo = "Khách trả thừa " + du.toPlainString() + " đ so với số còn phải thu " + phieu.getAmount()
                .toPlainString() + " đ (phiếu " + phieu.getReceiptNo() + " ghi nhận đúng số còn phải thu).";
        RefundRequest rr = refundRepository.save(RefundRequest.builder()
                .tenantId(t)
                .branchId(branch)
                .orderId(o.getId())
                .originalPaymentId(phieu.getId())
                .reasonCode(TuVungDotC.LY_DO_TRA_THUA)
                .amount(du)
                .method(method == null || !PHUONG_THUC_VAO.containsValue(method) ? "bank_transfer" : method)
                .reason(lyDo)
                .status(TuVungDotC.HOAN_REQUESTED)
                .execRequired(du.compareTo(thamSoTien.nguongHoanCanBanDieuHanh(t)) > 0)
                .requestedBy(phieu.getReceivedBy().getId())
                .idempotencyKey(key)
                .build());
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("lyDo", TuVungDotC.LY_DO_TRA_THUA);
        sau.put("soTien", du.toPlainString());
        sau.put("phieuGoc", phieu.getReceiptNo());
        auditService.log("RefundRequest", rr.getId(), "REFUND_REQUEST", null, sau, branch);
        return rr;
    }

    /* ════════════════════════ Duyệt / từ chối / rút ════════════════════════ */

    @Transactional
    public TienViews.YeuCauHoan duyet(String id, TienViews.GhiChu in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        RefundRequest rr = khoa(p, id);
        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        String truoc = rr.getStatus();
        String action;
        switch (truoc) {
            case TuVungDotC.HOAN_REQUESTED -> {
                tuDuyet(p, rr);
                permissionEvaluator.requirePermission(p, MaQuyenSrs.REFUND_APPROVE, rr.getBranchId());
                rr.setChiefApprovedBy(p.getUserId());
                rr.setChiefApprovedAt(OffsetDateTime.now());
                rr.setStatus(Boolean.TRUE.equals(rr.getExecRequired())
                        ? TuVungDotC.HOAN_CHIEF_APPROVED : TuVungDotC.HOAN_APPROVED);
                action = "REFUND_APPROVE_CHIEF";
            }
            case TuVungDotC.HOAN_CHIEF_APPROVED -> {
                tuDuyet(p, rr);
                if (rr.getChiefApprovedBy() != null && rr.getChiefApprovedBy() == p.getUserId()) {
                    throw new ProblemException(409, "Bạn đã duyệt bậc Kế toán trưởng của yêu cầu này — bậc Ban "
                            + "điều hành phải do người khác duyệt.", null, "SELF_APPROVAL_NOT_ALLOWED");
                }
                permissionEvaluator.requirePermission(p, MaQuyenSrs.REFUND_APPROVE_EXEC, rr.getBranchId());
                rr.setExecApprovedBy(p.getUserId());
                rr.setExecApprovedAt(OffsetDateTime.now());
                rr.setStatus(TuVungDotC.HOAN_APPROVED);
                action = "REFUND_APPROVE_EXEC";
            }
            default -> throw new ProblemException(409, "Yêu cầu không ở bước chờ duyệt ("
                    + TuVungDotC.HOAN_FE.get(truoc) + ").", null, "INVALID_TRANSITION");
        }
        if (ghiChu != null) rr.setDecisionNote(ghiChu);
        luu(rr);
        auditService.log("RefundRequest", rr.getId(), action, Map.of("trangThai", truoc),
                ghiChu == null ? Map.of("trangThai", rr.getStatus()) : Map.of("trangThai", rr.getStatus(), "ghiChu", ghiChu),
                rr.getBranchId());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("hoan_tien", rr.getId());
        return chiTiet(p, rr.getId());
    }

    @Transactional
    public TienViews.YeuCauHoan tuChoi(String id, TienViews.GhiChu in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        RefundRequest rr = khoa(p, id);
        String ghiChu = in == null ? null : LeadFlow.trimToNull(in.ghiChu());
        String truoc = rr.getStatus();
        if (!TuVungDotC.HOAN_REQUESTED.equals(truoc) && !TuVungDotC.HOAN_CHIEF_APPROVED.equals(truoc)) {
            throw new ProblemException(409, "Yêu cầu không ở bước chờ duyệt.", null, "INVALID_TRANSITION");
        }
        tuDuyet(p, rr);
        permissionEvaluator.requirePermission(p, TuVungDotC.HOAN_REQUESTED.equals(truoc)
                ? MaQuyenSrs.REFUND_APPROVE : MaQuyenSrs.REFUND_APPROVE_EXEC, rr.getBranchId());
        if (ghiChu == null) {
            throw new ProblemException(400, "Từ chối phải ghi lý do.",
                    Map.of("ghiChu", List.of("Ghi lý do từ chối.")), "REASON_REQUIRED");
        }
        rr.setStatus(TuVungDotC.HOAN_REJECTED);
        rr.setRejectedBy(p.getUserId());
        rr.setRejectedAt(OffsetDateTime.now());
        rr.setDecisionNote(ghiChu);
        luu(rr);
        auditService.log("RefundRequest", rr.getId(), "REFUND_REJECT", Map.of("trangThai", truoc),
                Map.of("trangThai", rr.getStatus(), "ghiChu", ghiChu), rr.getBranchId());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("hoan_tien", rr.getId());
        return chiTiet(p, rr.getId());
    }

    @Transactional
    public TienViews.YeuCauHoan rut(String id) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        RefundRequest rr = khoa(p, id);
        if (rr.getRequestedBy() != p.getUserId()) {
            throw new ProblemException(403, "Chỉ người lập mới rút được yêu cầu hoàn.");
        }
        String truoc = rr.getStatus();
        if (!TuVungDotC.HOAN_REQUESTED.equals(truoc) && !TuVungDotC.HOAN_CHIEF_APPROVED.equals(truoc)) {
            throw new ProblemException(409, "Yêu cầu đã duyệt xong / đã đóng — không rút được nữa.", null,
                    "INVALID_TRANSITION");
        }
        rr.setStatus(TuVungDotC.HOAN_CANCELLED);
        rr.setCancelledAt(OffsetDateTime.now());
        luu(rr);
        auditService.log("RefundRequest", rr.getId(), "REFUND_CANCEL", Map.of("trangThai", truoc),
                Map.of("trangThai", rr.getStatus()), rr.getBranchId());
        return chiTiet(p, rr.getId());
    }

    /* ════════════════════════ Chi ════════════════════════ */

    @Transactional
    public TienViews.YeuCauHoan chi(String id, TienViews.ChiHoan in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        long t = p.getActiveTenantId();
        RefundRequest rr = khoa(p, id);
        permissionEvaluator.requirePermission(p, MaQuyenSrs.REFUND_PAY, rr.getBranchId());
        switch (rr.getStatus()) {
            case TuVungDotC.HOAN_APPROVED -> { }
            case TuVungDotC.HOAN_PAID -> throw new ProblemException(409, "Yêu cầu đã chi — mỗi yêu cầu chỉ chi một lần.",
                    null, "REFUND_ALREADY_PAID");
            case TuVungDotC.HOAN_CHIEF_APPROVED -> throw new ProblemException(409,
                    "Số tiền hoàn vượt ngưỡng — còn chờ Ban điều hành duyệt, chưa chi được.", null, "REFUND_NOT_APPROVED");
            case TuVungDotC.HOAN_REQUESTED -> throw new ProblemException(409,
                    "Yêu cầu chưa được Kế toán trưởng duyệt, chưa chi được.", null, "REFUND_NOT_APPROVED");
            default -> throw new ProblemException(409, "Yêu cầu đã đóng ("
                    + TuVungDotC.HOAN_FE.get(rr.getStatus()) + ").", null, "INVALID_TRANSITION");
        }
        ChiHoanVao v = in == null ? new ChiHoanVao(null, null, null, null)
                : new ChiHoanVao(LeadFlow.trimToNull(in.phuongThuc()), LeadFlow.trimToNull(in.maGiaoDich()),
                LeadFlow.trimToNull(in.taiKhoanNhan()), LeadFlow.trimToNull(in.chuKyKhach()));
        String method = v.phuongThuc() == null ? rr.getMethod() : PHUONG_THUC_VAO.get(v.phuongThuc());
        if (method == null) {
            throw ProblemException.field(400, "Phương thức chi không hợp lệ.", "phuongThuc",
                    "Chọn tiền mặt, chuyển khoản hoặc thẻ.");
        }
        if (!"cash".equals(method) && v.maGiaoDich() == null) {
            throw ProblemException.field(400, "Nhập mã giao dịch.", "maGiaoDich",
                    "Chi chuyển khoản / thẻ phải ghi mã giao dịch.");
        }
        if (v.maGiaoDich() != null && v.maGiaoDich().length() > 150) {
            throw ProblemException.field(400, "Mã giao dịch quá dài.", "maGiaoDich", "Tối đa 150 ký tự.");
        }
        if (v.taiKhoanNhan() != null && v.taiKhoanNhan().length() > 200) {
            throw ProblemException.field(400, "Tài khoản nhận quá dài.", "taiKhoanNhan", "Tối đa 200 ký tự.");
        }

        OffsetDateTime luc = OffsetDateTime.now();
        Map<String, Object> sau = new LinkedHashMap<>();
        if (TuVungDotC.LY_DO_TRA_THUA.equals(rr.getReasonCode())) {
            /* Phần dư đến qua chuyển khoản / thẻ và chưa từng vào két: chi tiền mặt từ két sẽ làm két
               thiếu mà không có chứng từ nào giải thích. */
            if ("cash".equals(method)) {
                throw ProblemException.field(400, "Phần trả thừa hoàn qua chuyển khoản / thẻ.", "phuongThuc",
                        "Tiền trả thừa không nằm trong két — chọn chuyển khoản.");
            }
            Object st = em.createNativeQuery("select status from payments where tenant_id = :t and id = :p")
                    .setParameter("t", t).setParameter("p", rr.getOriginalPaymentId()).getSingleResult();
            if (!"confirmed".equals(st)) {
                throw new ProblemException(409, "Khoản thu gốc chưa được xác nhận tiền về — chưa hoàn phần trả thừa.",
                        null, "PAYMENT_NOT_CONFIRMED");
            }
        } else {
            Long ca = null;
            if ("cash".equals(method)) {
                List<?> mo = em.createNativeQuery("""
                                select id from cash_sessions
                                 where tenant_id = :t and branch_id = :b and register_code = 'MAIN' and status = 'open'
                                """)
                        .setParameter("t", t).setParameter("b", rr.getBranchId()).getResultList();
                if (mo.isEmpty()) {
                    throw new ProblemException(409, "CLB chưa mở ca thu ngân. Chi tiền mặt phải ra từ két: mở ca ở màn "
                            + "Bán vé ngày tại quầy trước, hoặc chi chuyển khoản.", null, "SHIFT_NOT_OPEN");
                }
            }
            paymentRepository.lockReceiptNo(t);
            Object max = em.createNativeQuery("""
                            select max(cast(substring(receipt_no from 4) as bigint)) from payments
                             where tenant_id = :t and receipt_no ~ '^PC-[0-9]+$'
                            """)
                    .setParameter("t", t).getSingleResult();
            String so = String.format(TuVungDotC.MAU_SO_PHIEU_CHI, max == null ? 1 : ((Number) max).longValue() + 1);
            User nguoi = em.getReference(User.class, p.getUserId());
            Payment phieuChi = Payment.builder()
                    .tenant(em.getReference(Tenant.class, t))
                    .receiptNo(so)
                    .order(em.getReference(Order.class, rr.getOrderId()))
                    .direction(TuVungDotC.PHIEU_CHI_DIRECTION)
                    .originalPayment(em.getReference(Payment.class, rr.getOriginalPaymentId()))
                    .method(method)
                    .status("confirmed")
                    .amount(rr.getAmount())
                    .posFee(BigDecimal.ZERO)
                    .paidAt(luc)
                    .confirmedAt(luc)
                    .receivedBy(nguoi)
                    .confirmedBy(nguoi)
                    .externalReference(v.maGiaoDich())
                    .idempotencyKey("hoan:" + rr.getId())
                    .notes(rr.getReason())
                    .build();
            try {
                em.persist(phieuChi);
                em.flush();
            } catch (RuntimeException e) {
                throw doiLoiDb(e);
            }
            /* PAY-15: phiếu chi tiền mặt vào ca đang mở — tiền mặt kỳ vọng của ca giảm đúng số chi. */
            ganCa.ganPhieuMoi(t, rr.getBranchId(), phieuChi.getId(), method, "refund");
            Object caId = em.createNativeQuery("select cash_session_id from payments where tenant_id = :t and id = :p")
                    .setParameter("t", t).setParameter("p", phieuChi.getId()).getSingleResult();
            ca = caId == null ? null : ((Number) caId).longValue();
            rr.setRefundPaymentId(phieuChi.getId());
            rr.setCashSessionId(ca);
            sau.put("phieuChi", so);
            if (ca != null) sau.put("ca", ca);
        }
        rr.setMethod(method);
        rr.setStatus(TuVungDotC.HOAN_PAID);
        rr.setPaidBy(p.getUserId());
        rr.setPaidAt(luc);
        rr.setPayoutReference(v.maGiaoDich());
        rr.setPayoutAccount(v.taiKhoanNhan());
        rr.setCustomerSignatureRef(v.chuKyKhach());
        luu(rr);
        sau.put("soTien", rr.getAmount().toPlainString());
        sau.put("phuongThuc", method);
        if (v.maGiaoDich() != null) sau.put("maGiaoDich", v.maGiaoDich());
        auditService.log("RefundRequest", rr.getId(), "REFUND_PAY", Map.of("trangThai", TuVungDotC.HOAN_APPROVED),
                sau, rr.getBranchId());
        return chiTiet(p, rr.getId());
    }

    private record ChiHoanVao(String phuongThuc, String maGiaoDich, String taiKhoanNhan, String chuKyKhach) {}

    /* ════════════════════════ Đọc ════════════════════════ */

    @Transactional(readOnly = true)
    public TienViews.YeuCauHoan xem(String id) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        Long rid = LeadFlow.parseIdOrNull(id);
        if (rid == null) throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        RefundRequest rr = refundRepository.findByTenantIdAndId(p.getActiveTenantId(), rid)
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy yêu cầu hoàn."));
        if (!thayDuoc(p, rr.getBranchId(), false) && rr.getRequestedBy() != p.getUserId()) {
            throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        }
        return chiTiet(p, rid);
    }

    /**
     * Hàng chờ / tra cứu, một trang, mới nhất trước (ổn định theo giờ lập + id). Thấy các CLB mình có một
     * quyền hoàn tiền, cộng yêu cầu do chính mình lập.
     */
    @Transactional(readOnly = true)
    public Paged<TienViews.YeuCauHoan> danhSach(String locationId, String trangThai, String orderId,
                                                String changeRequestId, Integer page, Integer pageSize) {
        int trang = Paged.trang(page);
        int co = Paged.co(pageSize);
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        long t = p.getActiveTenantId();
        Long huyGoi = LeadFlow.parseIdOrNull(changeRequestId);
        List<Long> clb = new ArrayList<>();
        Long loc = LeadFlow.parseIdOrNull(locationId);
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t order by id")
                .setParameter("t", t).getResultList()) {
            long b = ((Number) o).longValue();
            if (loc != null && loc != b) continue;
            if (thayDuoc(p, b, huyGoi != null)) clb.add(b);
        }
        String tt = LeadFlow.trimToNull(trangThai);
        List<String> st = tt == null || "tat-ca".equals(tt) ? List.of() : TRANG_THAI_VAO.get(tt);
        if (st == null) throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai",
                "Chọn cho-duyet, cho-bdh-duyet, da-duyet, da-chi, tu-choi, da-huy hoặc dang-mo.");
        Long don = LeadFlow.parseIdOrNull(orderId);

        String loc_ = """
                         and (r.branch_id in (:clb) or r.requested_by = :u)
                         and (:loc = 0 or r.branch_id = :loc)
                         and (:coSt = false or r.status in (:st))
                         and (:don = 0 or r.order_id = :don)
                         and (:huy = 0 or r.membership_change_request_id = :huy)
                        """;
        java.util.function.Function<String, jakarta.persistence.Query> cau = sql -> em.createNativeQuery(sql)
                .setParameter("t", t)
                .setParameter("clb", clb.isEmpty() ? List.of(-1L) : clb)
                .setParameter("u", p.getUserId())
                .setParameter("loc", loc == null ? 0L : loc)
                .setParameter("coSt", !st.isEmpty())
                .setParameter("st", st.isEmpty() ? List.of("-") : st)
                .setParameter("don", don == null ? 0L : don)
                .setParameter("huy", huyGoi == null ? 0L : huyGoi);
        long total = ((Number) cau.apply("select count(*) from (" + SQL_DOC + loc_ + ") z").getSingleResult()).longValue();
        List<?> rows = cau.apply(SQL_DOC + loc_ + " order by r.requested_at desc, r.id desc limit :lim offset :off")
                .setParameter("lim", co).setParameter("off", Paged.boQua(trang, co))
                .getResultList();
        Map<String, Boolean> quyen = new HashMap<>();
        List<TienViews.YeuCauHoan> ra = new ArrayList<>();
        for (Object row : rows) ra.add(dung(p, (Object[]) row, quyen));
        return Paged.of(ra, trang, co, total);
    }

    /** Phiếu thu đã xác nhận của một đơn, kèm số còn hoàn được — cho form lập yêu cầu hoàn. */
    @Transactional(readOnly = true)
    public List<TienViews.PhieuThuHoanDuoc> phieuThuGoc(String orderId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        long t = p.getActiveTenantId();
        Long o = LeadFlow.parseIdOrNull(orderId);
        if (o == null) throw ProblemException.notFound("Không tìm thấy đơn.");
        Object[] don = motDong(em.createNativeQuery("select id, branch_id from orders where tenant_id = :t and id = :o")
                .setParameter("t", t).setParameter("o", o), "Không tìm thấy đơn.");
        long branch = ((Number) don[1]).longValue();
        if (!thayDuoc(p, branch, true)) throw ProblemException.notFound("Không tìm thấy đơn.");
        List<TienViews.PhieuThuHoanDuoc> ra = new ArrayList<>();
        for (Object row : em.createNativeQuery("""
                        select p.id, p.receipt_no, p.amount, p.method, cast(extract(epoch from p.paid_at) * 1000 as bigint),
                               coalesce((select sum(x.amount) from payments x where x.tenant_id = p.tenant_id
                                           and x.original_payment_id = p.id and x.direction = 'refund'
                                           and x.status in ('pending', 'confirmed')), 0),
                               coalesce((select sum(r.amount) from refund_requests r where r.tenant_id = p.tenant_id
                                           and r.original_payment_id = p.id and r.reason_code <> 'tra_thua'
                                           and r.status in ('requested', 'chief_approved', 'approved')), 0)
                          from payments p
                         where p.tenant_id = :t and p.order_id = :o and p.direction = 'receipt' and p.status = 'confirmed'
                         order by p.paid_at, p.id
                        """)
                .setParameter("t", t).setParameter("o", o).getResultList()) {
            Object[] r = (Object[]) row;
            long so = BienNhanService.vnd(r[2]);
            long da = BienNhanService.vnd(r[5]);
            long cho = BienNhanService.vnd(r[6]);
            ra.add(new TienViews.PhieuThuHoanDuoc(String.valueOf(((Number) r[0]).longValue()), (String) r[1], so,
                    BienNhanService.PHUONG_THUC_RA.getOrDefault((String) r[3], "khac"), CaThuNganService.isoMs(r[4]),
                    da, cho, Math.max(0, so - da - cho)));
        }
        return ra;
    }

    /* ════════════════════════ Dựng view ════════════════════════ */

    private static final String TEN = "(select coalesce(e.full_name, u.login) from users u left join employees e "
            + "on e.tenant_id = u.tenant_id and e.id = u.employee_id where u.tenant_id = r.tenant_id and u.id = %s)";
    private static final String MS = "cast(extract(epoch from %s) * 1000 as bigint)";

    private static final String SQL_DOC = "select r.id, r.order_id, o.order_no, k.id, k.contract_no, c.full_name, o.notes, "
            + "r.branch_id, b.name, r.original_payment_id, pg.receipt_no, pg.amount, pg.method, r.reason_code, "
            + "r.membership_change_request_id, r.membership_id, r.amount, r.method, r.reason, r.status, r.exec_required, "
            + "r.requested_by, " + TEN.formatted("r.requested_by") + ", " + MS.formatted("r.requested_at") + ", "
            + "r.chief_approved_by, " + TEN.formatted("r.chief_approved_by") + ", " + MS.formatted("r.chief_approved_at") + ", "
            + "r.exec_approved_by, " + TEN.formatted("r.exec_approved_by") + ", " + MS.formatted("r.exec_approved_at") + ", "
            + "r.rejected_by, " + TEN.formatted("r.rejected_by") + ", " + MS.formatted("r.rejected_at") + ", r.decision_note, "
            + "r.paid_by, " + TEN.formatted("r.paid_by") + ", " + MS.formatted("r.paid_at") + ", "
            + "r.refund_payment_id, pc.receipt_no, r.payout_reference, r.payout_account "
            + "from refund_requests r "
            + "join orders o on o.tenant_id = r.tenant_id and o.id = r.order_id "
            + "join branches b on b.tenant_id = r.tenant_id and b.id = r.branch_id "
            + "join payments pg on pg.tenant_id = r.tenant_id and pg.id = r.original_payment_id "
            + "left join payments pc on pc.tenant_id = r.tenant_id and pc.id = r.refund_payment_id "
            + "left join contracts k on k.tenant_id = o.tenant_id and k.order_id = o.id "
            + "left join customers c on c.tenant_id = o.tenant_id and c.id = o.customer_id "
            + "where r.tenant_id = :t ";

    private TienViews.YeuCauHoan chiTiet(TenantUserPrincipal p, long id) {
        flush();
        List<?> rows = em.createNativeQuery(SQL_DOC + " and r.id = :id")
                .setParameter("t", p.getActiveTenantId()).setParameter("id", id).getResultList();
        if (rows.isEmpty()) throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        return dung(p, (Object[]) rows.getFirst(), new HashMap<>());
    }

    private TienViews.YeuCauHoan dung(TenantUserPrincipal p, Object[] r, Map<String, Boolean> quyen) {
        long branch = ((Number) r[7]).longValue();
        String status = (String) r[19];
        long lap = ((Number) r[21]).longValue();
        Long ktt = r[24] == null ? null : ((Number) r[24]).longValue();
        long u = p.getUserId();

        List<String> hanhDong = new ArrayList<>();
        boolean duyetDuoc = switch (status) {
            case TuVungDotC.HOAN_REQUESTED -> lap != u && co(p, quyen, branch, MaQuyenSrs.REFUND_APPROVE);
            case TuVungDotC.HOAN_CHIEF_APPROVED -> lap != u && (ktt == null || ktt != u)
                    && co(p, quyen, branch, MaQuyenSrs.REFUND_APPROVE_EXEC);
            default -> false;
        };
        if (duyetDuoc) {
            hanhDong.add("duyet");
            hanhDong.add("tu-choi");
        }
        if (lap == u && (TuVungDotC.HOAN_REQUESTED.equals(status) || TuVungDotC.HOAN_CHIEF_APPROVED.equals(status))) {
            hanhDong.add("rut");
        }
        if (TuVungDotC.HOAN_APPROVED.equals(status) && co(p, quyen, branch, MaQuyenSrs.REFUND_PAY)) hanhDong.add("chi");

        String khach = r[5] != null ? (String) r[5] : BienNhanService.khachVangLai((String) r[6]);
        return new TienViews.YeuCauHoan(
                id(r[0]), id(r[1]), (String) r[2], id(r[3]), (String) r[4], khach, id(r[7]), (String) r[8],
                new TienViews.PhieuGoc(id(r[9]), (String) r[10], BienNhanService.vnd(r[11]),
                        BienNhanService.PHUONG_THUC_RA.getOrDefault((String) r[12], "khac")),
                TuVungDotC.LY_DO_HOAN_FE.getOrDefault((String) r[13], (String) r[13]), id(r[14]), id(r[15]),
                BienNhanService.vnd(r[16]), BienNhanService.PHUONG_THUC_RA.getOrDefault((String) r[17], "khac"),
                (String) r[18], TuVungDotC.HOAN_FE.getOrDefault(status, status), Boolean.TRUE.equals(r[20]),
                nguoi(r[21], r[22], r[23]), nguoi(r[24], r[25], r[26]), nguoi(r[27], r[28], r[29]),
                nguoi(r[30], r[31], r[32]), (String) r[33], nguoi(r[34], r[35], r[36]),
                r[37] == null ? null : new TienViews.PhieuChi(id(r[37]), (String) r[38]),
                (String) r[39], (String) r[40], CaThuNganService.isoMs(r[23]), hanhDong);
    }

    private boolean co(TenantUserPrincipal p, Map<String, Boolean> quyen, long branch, String ma) {
        return quyen.computeIfAbsent(branch + ":" + ma, k -> permissionEvaluator.hasPermission(p, ma, branch));
    }

    private boolean thayDuoc(TenantUserPrincipal p, long branch, boolean theoHuyGoi) {
        for (String q : QUYEN_HOAN) if (permissionEvaluator.hasPermission(p, q, branch)) return true;
        if (theoHuyGoi) {
            for (String q : QUYEN_XEM_THEO_HUY_GOI) if (permissionEvaluator.hasPermission(p, q, branch)) return true;
        }
        return false;
    }

    private static TienViews.Nguoi nguoi(Object id, Object ten, Object luc) {
        if (id == null) return null;
        return new TienViews.Nguoi(id(id), (String) ten, CaThuNganService.isoMs(luc));
    }

    private static String id(Object o) {
        return o == null ? null : String.valueOf(((Number) o).longValue());
    }

    /* ════════════════════════ Tiện ích ════════════════════════ */

    /** Phiếu gốc − đã hoàn (phiếu chi chờ / đã xác nhận) − yêu cầu đang chờ (không tính trả thừa). */
    private long conHoanDuoc(long t, long gocId, BigDecimal soGoc) {
        Object da = em.createNativeQuery("""
                        select coalesce(sum(amount), 0) from payments
                         where tenant_id = :t and original_payment_id = :p and direction = 'refund'
                           and status in ('pending', 'confirmed')
                        """)
                .setParameter("t", t).setParameter("p", gocId).getSingleResult();
        Object cho = em.createNativeQuery("""
                        select coalesce(sum(amount), 0) from refund_requests
                         where tenant_id = :t and original_payment_id = :p and reason_code <> 'tra_thua'
                           and status in (:st)
                        """)
                .setParameter("t", t).setParameter("p", gocId).setParameter("st", DANG_CHO).getSingleResult();
        return Math.max(0, BienNhanService.vnd(soGoc) - BienNhanService.vnd(da) - BienNhanService.vnd(cho));
    }

    private RefundRequest khoa(TenantUserPrincipal p, String id) {
        Long rid = LeadFlow.parseIdOrNull(id);
        if (rid == null) throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        RefundRequest rr = em.find(RefundRequest.class, rid, LockModeType.PESSIMISTIC_WRITE);
        if (rr == null || rr.getTenantId() != p.getActiveTenantId()) {
            throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        }
        if (!thayDuoc(p, rr.getBranchId(), false) && rr.getRequestedBy() != p.getUserId()) {
            throw ProblemException.notFound("Không tìm thấy yêu cầu hoàn.");
        }
        return rr;
    }

    /** AC-033 — người lập không duyệt / từ chối yêu cầu của chính mình, kể cả khi có quyền duyệt. */
    private static void tuDuyet(TenantUserPrincipal p, RefundRequest rr) {
        if (rr.getRequestedBy() == p.getUserId()) {
            throw new ProblemException(409, "Không tự duyệt yêu cầu hoàn do chính mình lập.", null,
                    "SELF_APPROVAL_NOT_ALLOWED");
        }
    }

    private void luu(RefundRequest rr) {
        try {
            refundRepository.save(rr);
            em.flush();
        } catch (RuntimeException e) {
            throw doiLoiDb(e);
        }
    }

    private void flush() {
        try {
            em.flush();
        } catch (RuntimeException e) {
            throw doiLoiDb(e);
        }
    }

    /** Ràng buộc / trigger của DB → 409 có mã SRS. */
    static RuntimeException doiLoiDb(RuntimeException e) {
        for (Throwable c = e; c != null; c = c.getCause()) {
            String m = c.getMessage();
            if (m == null) continue;
            if (m.contains("ck_rr_four_eyes")) {
                return new ProblemException(409, "Không tự duyệt yêu cầu hoàn do chính mình lập.", null,
                        "SELF_APPROVAL_NOT_ALLOWED");
            }
            if (m.contains("vượt phiếu gốc")) {
                return new ProblemException(409, "Tổng hoàn vượt khoản thu gốc.", null, "REFUND_EXCEEDS_BALANCE");
            }
            if (m.contains("uq_rr_idempotency")) {
                return new ProblemException(409, "Yêu cầu hoàn này đã được lập.", null, "IDEMPOTENCY_CONFLICT");
            }
            if (m.contains("đã chốt")) return ProblemException.conflict("Ngày làm việc đã chốt, không ghi thêm phiếu chi.");
            if (m.contains("đã đóng")) return ProblemException.conflict("Ca đã đóng.");
        }
        return e;
    }

    private static Object[] motDong(jakarta.persistence.Query q, String khongThay) {
        Object r = q.getResultList().stream().findFirst().orElse(null);
        if (r == null) throw ProblemException.notFound(khongThay);
        return (Object[]) r;
    }
}
