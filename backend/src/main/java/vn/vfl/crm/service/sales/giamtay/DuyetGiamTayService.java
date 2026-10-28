package vn.vfl.crm.service.sales.giamtay;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.GiamTayViews;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.DiscountApprovalRequest;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.DiscountApprovalRequestRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.MaQuyenSrs;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.catalog.voucher.TraLuotVoucherService;
import vn.vfl.crm.service.sales.contract.ContractDiscountService;
import vn.vfl.crm.service.thamso.ThamSoTien;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * ORD-01 — giảm tay vượt hạn mức phải được duyệt trước khi chốt bán. ĐIỂM MÓC đợt C: thân lớp do
 * <b>c_donhang</b> viết; chữ ký do giám sát chốt (c_hopdong đã gọi sẵn ở HopDongCommandService).
 *
 * <h2>Nguồn sự thật</h2>
 * Mức giảm tay của báo giá là dòng {@code contract_discounts} nguồn {@code manual} (ghi bởi bộ tính giá,
 * kèm vân tay của cả báo giá). Yêu cầu duyệt ({@code discount_approval_requests}, V35) chỉ có giá trị
 * cho ĐÚNG vân tay + số tiền đó: sửa báo giá là yêu cầu cũ hết giá trị.
 *
 * <h2>Hạn mức (RV-T25, giả định G10)</h2>
 * Tỷ lệ = số giảm tay / tổng giá niêm yết của đơn. Người lập có {@code DISCOUNT_APPROVE_L2} tại CLB tự
 * áp tới trần (30%); có {@code DISCOUNT_APPROVE_L1} (Quản lý CLB) tới 15%; còn lại (Sale…) tới 5%. Giá
 * trị đọc từ {@link ThamSoTien#hanMucGiam}. Trong hạn mức → áp ngay (BR-29: Quản lý CLB được tự áp giảm
 * trong hạn mức). Vượt → yêu cầu {@code L1} nếu tỷ lệ ≤ hạn mức Quản lý, {@code L2} nếu lớn hơn.
 *
 * <h2>Duyệt</h2>
 * L1: người có L1 hoặc L2 tại CLB của đơn; L2: chỉ L2. Người duyệt ≠ người lập (BR-29 — CHECK
 * {@code ck_dar_four_eyes} chặn lại ở DB). Từ chối bắt buộc ghi chú. Người lập được rút khi còn chờ.
 */
@Service
public class DuyetGiamTayService {

    /** FAIL-04: đóng việc "chờ duyệt" ngay khi quyết định, không chờ SYS-05. Không bắt buộc: unit test tự dựng service. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.thongbao.ThongBaoGhi thongBaoGhi;

    /** Tình trạng duyệt giảm tay của một báo giá. */
    public enum TinhTrang {
        /** Không có giảm tay, hoặc giảm tay trong hạn mức của người lập (đã áp ngay). */
        KHONG_CAN,
        /** Có yêu cầu đang chờ duyệt — chưa được chốt bán, chưa thu tiền. */
        CHO_DUYET,
        /** Đã được duyệt cho đúng báo giá hiện tại. */
        DA_DUYET,
        /** Bị từ chối — phải sửa mức giảm. */
        TU_CHOI
    }

    static final String L1 = "L1";
    static final String L2 = "L2";
    private static final DateTimeFormatter ISO_UTC =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    @PersistenceContext
    private EntityManager em;

    private final DiscountApprovalRequestRepository repository;
    private final ContractDiscountService discountService;
    private final PermissionEvaluator permissionEvaluator;
    private final ThamSoTien thamSo;
    private final AuditService auditService;
    private final TraLuotVoucherService traLuotVoucher;

    public DuyetGiamTayService(DiscountApprovalRequestRepository repository,
                               ContractDiscountService discountService,
                               PermissionEvaluator permissionEvaluator,
                               ThamSoTien thamSo,
                               AuditService auditService,
                               TraLuotVoucherService traLuotVoucher) {
        this.repository = repository;
        this.discountService = discountService;
        this.permissionEvaluator = permissionEvaluator;
        this.thamSo = thamSo;
        this.auditService = auditService;
        this.traLuotVoucher = traLuotVoucher;
    }

    // ════════════════════════════════════════════════════════════════════
    // Hạn mức
    // ════════════════════════════════════════════════════════════════════

    /** Hạn mức của người lập tại CLB: tỷ lệ tự áp được + tên vai trò quyết định nó. */
    public record HanMucNguoi(BigDecimal tyLe, String vaiTro, ThamSoTien.HanMucGiam bang) {

        public GiamTayViews.HanMuc view() {
            return new GiamTayViews.HanMuc(tyLe.doubleValue(), vaiTro, bang.saleToiDa().doubleValue(),
                    bang.quanLyToiDa().doubleValue(), bang.tranTong().doubleValue());
        }
    }

    /** Phân loại một mức giảm tay so với hạn mức người lập. */
    public record PhanLoai(BigDecimal tyLe, boolean canDuyet, String cap) {
    }

    /** Hạn mức của người đang đăng nhập tại CLB (dùng cho preview và khi lưu báo giá). */
    public HanMucNguoi hanMucCuaToi(Long branchId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        ThamSoTien.HanMucGiam bang = thamSo.hanMucGiam(p.getActiveTenantId());
        return hanMuc(bang,
                permissionEvaluator.hasPermission(p, MaQuyenSrs.DISCOUNT_APPROVE_L2, branchId),
                permissionEvaluator.hasPermission(p, MaQuyenSrs.DISCOUNT_APPROVE_L1, branchId));
    }

    private static HanMucNguoi hanMuc(ThamSoTien.HanMucGiam bang, boolean l2, boolean l1) {
        if (l2) return new HanMucNguoi(bang.tranTong(), "ban-dieu-hanh", bang);
        if (l1) return new HanMucNguoi(bang.quanLyToiDa(), "quan-ly", bang);
        return new HanMucNguoi(bang.saleToiDa(), "sale", bang);
    }

    /**
     * Hạn mức của một người BẤT KỲ (không phải người đang đăng nhập) — đọc vai trò từ DB. Dùng khi
     * kiểm lại một báo giá do người khác lưu (chốt bán, thu tiền).
     */
    private HanMucNguoi hanMucCua(Long tenantId, Long userId, Long branchId) {
        ThamSoTien.HanMucGiam bang = thamSo.hanMucGiam(tenantId);
        if (userId == null) return hanMuc(bang, false, false);
        TenantUserPrincipal p = hienTaiNeuCo();
        if (p != null && Objects.equals(p.getUserId(), userId)
                && Objects.equals(p.getActiveTenantId(), tenantId)) {
            return hanMucCuaToi(branchId);
        }
        @SuppressWarnings("unchecked")
        List<Object> ma = em.createNativeQuery("""
                        select p.code from tenant_user_roles x
                          join app_role_permissions rp on rp.tenant_id = x.tenant_id and rp.role_id = x.role_id
                          join permissions p on p.id = rp.permission_id
                         where x.tenant_id = :t and x.user_id = :u
                        union
                        select p.code from user_branch_roles x
                          join app_role_permissions rp on rp.tenant_id = x.tenant_id and rp.role_id = x.role_id
                          join permissions p on p.id = rp.permission_id
                         where x.tenant_id = :t and x.user_id = :u and x.branch_id = :b
                        """)
                .setParameter("t", tenantId).setParameter("u", userId).setParameter("b", branchId)
                .getResultList();
        Set<String> quyen = MaQuyenSrs.moRong(ma.stream().map(String::valueOf).toList());
        return hanMuc(bang, quyen.contains(MaQuyenSrs.DISCOUNT_APPROVE_L2),
                quyen.contains(MaQuyenSrs.DISCOUNT_APPROVE_L1));
    }

    /** So mức giảm tay với hạn mức. {@code tyLe} 6 chữ số, so "lớn hơn" (đúng 5% là trong hạn mức). */
    public static PhanLoai phanLoai(BigDecimal base, BigDecimal giamTay, HanMucNguoi hm) {
        if (giamTay == null || giamTay.signum() <= 0 || base == null || base.signum() <= 0) {
            return new PhanLoai(BigDecimal.ZERO, false, null);
        }
        BigDecimal tyLe = giamTay.divide(base, 6, RoundingMode.HALF_UP);
        boolean can = tyLe.compareTo(hm.tyLe()) > 0;
        String cap = !can ? null : tyLe.compareTo(hm.bang().quanLyToiDa()) <= 0 ? L1 : L2;
        return new PhanLoai(tyLe, can, cap);
    }

    // ════════════════════════════════════════════════════════════════════
    // Điểm móc
    // ════════════════════════════════════════════════════════════════════

    /**
     * Gọi SAU khi lưu báo giá (tạo / sửa hợp đồng nháp; lập hợp đồng từ Lead) — cùng transaction.
     * So mức giảm tay với hạn mức vai trò của {@code actorUserId}; vượt thì lập / làm mới yêu cầu duyệt
     * (huỷ yêu cầu cũ lệch vân tay), trong hạn mức thì huỷ yêu cầu treo nếu có.
     *
     * @param contractId có thể null (đơn chưa có hợp đồng)
     */
    @Transactional
    public TinhTrang sauKhiLuuBaoGia(Order order, Long contractId, Long actorUserId) {
        Long tenantId = order.getTenant().getId();
        Long orderId = order.getId();
        Long branchId = order.getBranch().getId();
        ContractDiscount dong = discountService.giamTayCuaDon(tenantId, orderId).orElse(null);
        List<DiscountApprovalRequest> ds = repository.findByTenantIdAndOrderIdOrderByRequestedAtDesc(tenantId, orderId);

        /* 1. Yêu cầu đang chờ / đã duyệt mà KHÔNG khớp báo giá hiện tại thì hết giá trị: huỷ. Đã duyệt
              cũng huỷ — "đã duyệt cho một con số khác" không được để trông như "đã duyệt". */
        for (DiscountApprovalRequest r : ds) {
            boolean song = "pending".equals(r.getStatus()) || "approved".equals(r.getStatus());
            if (song && (dong == null || !khop(r, dong))) {
                huy(r, actorUserId, dong == null ? "Báo giá không còn giảm tay."
                        : "Báo giá đã sửa — yêu cầu lập cho báo giá cũ.", "approved".equals(r.getStatus()));
            }
        }
        if (dong == null) return TinhTrang.KHONG_CAN;

        HanMucNguoi hm = hanMucCua(tenantId, actorUserId, branchId);
        PhanLoai pl = phanLoai(dong.getBaseAmount(), dong.getSourceDiscount(), hm);
        if (!pl.canDuyet()) {
            // Trong hạn mức: áp ngay. Yêu cầu còn chờ (cùng báo giá, do người khác lập trước) thôi cần.
            for (DiscountApprovalRequest r : ds) {
                if ("pending".equals(r.getStatus())) {
                    huy(r, actorUserId, "Mức giảm nằm trong hạn mức của người lưu báo giá.", false);
                }
            }
            return TinhTrang.KHONG_CAN;
        }

        // 2. Đã có yêu cầu khớp đúng báo giá này (chờ / đã duyệt / bị từ chối) thì giữ nguyên.
        for (DiscountApprovalRequest r : ds) {
            if (!"cancelled".equals(r.getStatus()) && khop(r, dong)) {
                if (r.getContractId() == null && contractId != null) r.setContractId(contractId);
                return trangThai(r.getStatus());
            }
        }

        // 3. Lập yêu cầu mới.
        if (contractId == null) contractId = hopDongCuaDon(tenantId, orderId);
        BigDecimal giamKhac = BigDecimal.ZERO;
        for (ContractDiscount d : discountService.cuaDon(tenantId, orderId)) {
            if (!"manual".equals(d.getSource())) giamKhac = giamKhac.add(d.getDiscountAmount());
        }
        giamKhac = giamKhac.add(traLuotVoucher.giamDaTieu(tenantId, orderId));
        em.flush(); // yêu cầu cũ vừa huỷ phải xuống DB trước — chỉ mục "một pending mỗi đơn".
        DiscountApprovalRequest moi = repository.save(DiscountApprovalRequest.builder()
                .tenantId(tenantId)
                .branchId(branchId)
                .orderId(orderId)
                .contractId(contractId)
                .baseAmount(dong.getBaseAmount())
                .requestedAmount(dong.getSourceDiscount())
                /* Cột 4 chữ số: làm tròn LÊN để 0,00001 không thành 0 (ck_dar_rate > 0), và chặn trên ở
                   trần vì base × 0,30 làm tròn có thể đẩy tỷ lệ nhỉnh hơn 0,3000 một chút. */
                .requestedRate(pl.tyLe().setScale(4, RoundingMode.UP).min(new BigDecimal("0.3000")))
                .otherDiscountAmount(giamKhac)
                .requiredLevel(pl.cap())
                .reason(dong.getManualReason() == null || dong.getManualReason().isBlank()
                        ? "(không ghi)" : dong.getManualReason())
                .pricingFingerprint(dong.getPricingFingerprint())
                .status("pending")
                .requestedBy(actorUserId)
                .build());
        auditService.log("DiscountApprovalRequest", moi.getId(), "DISCOUNT_REQUEST", null,
                Map.of("donHang", orderId, "soTien", dong.getSourceDiscount().toPlainString(),
                        "tyLe", pl.tyLe().toPlainString(), "cap", pl.cap(),
                        "hanMucNguoiLap", hm.tyLe().toPlainString()), branchId);
        return TinhTrang.CHO_DUYET;
    }

    /**
     * Gọi TRƯỚC khi chốt bán (Báo giá → Chờ thu tiền) và trước khi ghi phiếu thu. Ném 409
     * {@code PENDING_DISCOUNT_APPROVAL} khi còn yêu cầu chưa duyệt / bị từ chối / lệch vân tay.
     */
    @Transactional(readOnly = true)
    public void kiemTruocChotBan(Order order) {
        TinhTrang tt = tinhTrang(order.getTenant().getId(), order.getId());
        if (tt == TinhTrang.CHO_DUYET) {
            throw new ProblemException(409,
                    "Giảm tay vượt hạn mức đang chờ duyệt — chưa chốt bán / thu tiền được.",
                    null, "PENDING_DISCOUNT_APPROVAL");
        }
        if (tt == TinhTrang.TU_CHOI) {
            throw new ProblemException(409,
                    "Yêu cầu giảm tay đã bị từ chối — sửa mức giảm trên báo giá rồi gửi lại.",
                    null, "PENDING_DISCOUNT_APPROVAL");
        }
    }

    /**
     * Tình trạng hiện tại (đọc), để màn hợp đồng hiện nhãn "Chờ duyệt giảm".
     *
     * <p>Không có yêu cầu nào khớp báo giá thì kiểm lại hạn mức của chính người đã lưu dòng giảm tay
     * ({@code contract_discounts.created_by}): trong hạn mức → không cần; vượt → coi như chờ duyệt (báo
     * giá đi một đường ghi không qua {@link #sauKhiLuuBaoGia}, hoặc người lập đã rút yêu cầu).
     */
    @Transactional(readOnly = true)
    public TinhTrang tinhTrang(Long tenantId, Long orderId) {
        if (tenantId == null || orderId == null) return TinhTrang.KHONG_CAN;
        ContractDiscount dong = discountService.giamTayCuaDon(tenantId, orderId).orElse(null);
        if (dong == null) return TinhTrang.KHONG_CAN;
        for (DiscountApprovalRequest r : repository.findByTenantIdAndOrderIdOrderByRequestedAtDesc(tenantId, orderId)) {
            if (!"cancelled".equals(r.getStatus()) && khop(r, dong)) return trangThai(r.getStatus());
        }
        Long branchId = clbCuaDon(tenantId, orderId);
        PhanLoai pl = phanLoai(dong.getBaseAmount(), dong.getSourceDiscount(),
                hanMucCua(tenantId, dong.getCreatedBy(), branchId));
        return pl.canDuyet() ? TinhTrang.CHO_DUYET : TinhTrang.KHONG_CAN;
    }

    // ════════════════════════════════════════════════════════════════════
    // Duyệt / từ chối / rút
    // ════════════════════════════════════════════════════════════════════

    @Transactional
    public GiamTayViews.YeuCau duyet(String id, GiamTayViews.GhiChu in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        DiscountApprovalRequest r = khoa(p, id);
        kiemNguoiQuyet(p, r);
        ContractDiscount dong = discountService.giamTayCuaDon(r.getTenantId(), r.getOrderId()).orElse(null);
        if (dong == null || !khop(r, dong)) {
            throw new ProblemException(409, "Báo giá đã sửa sau khi gửi yêu cầu — yêu cầu này không còn hiệu lực.",
                    null, "QUOTE_CHANGED");
        }
        String ghiChu = gon(in == null ? null : in.ghiChu());
        quyet(r, p.getUserId(), "approved", ghiChu);
        auditService.log("DiscountApprovalRequest", r.getId(), "DISCOUNT_APPROVE", "pending",
                ghiChu == null ? Map.of("status", "approved") : Map.of("status", "approved", "ghiChu", ghiChu),
                r.getBranchId());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("giam_tay", r.getId());
        return motYeuCau(p, r.getId());
    }

    @Transactional
    public GiamTayViews.YeuCau tuChoi(String id, GiamTayViews.GhiChu in) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        String ghiChu = gon(in == null ? null : in.ghiChu());
        if (ghiChu == null) {
            throw new ProblemException(400, "Từ chối phải ghi lý do.",
                    Map.of("ghiChu", List.of("Ghi lý do từ chối.")), "REASON_REQUIRED");
        }
        DiscountApprovalRequest r = khoa(p, id);
        kiemNguoiQuyet(p, r);
        quyet(r, p.getUserId(), "rejected", ghiChu);
        auditService.log("DiscountApprovalRequest", r.getId(), "DISCOUNT_REJECT", "pending",
                Map.of("status", "rejected", "ghiChu", ghiChu), r.getBranchId());
        if (thongBaoGhi != null) thongBaoGhi.dongViecDuyet("giam_tay", r.getId());
        return motYeuCau(p, r.getId());
    }

    /** Người lập rút yêu cầu của chính mình khi còn chờ. */
    @Transactional
    public GiamTayViews.YeuCau rut(String id) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        DiscountApprovalRequest r = khoa(p, id);
        if (!Objects.equals(r.getRequestedBy(), p.getUserId())) {
            throw new ProblemException(403, "Chỉ người lập mới rút được yêu cầu này.");
        }
        quyet(r, p.getUserId(), "cancelled", "Người lập rút yêu cầu.");
        auditService.log("DiscountApprovalRequest", r.getId(), "DISCOUNT_CANCEL", "pending",
                Map.of("status", "cancelled", "lyDo", "rut"), r.getBranchId());
        return motYeuCau(p, r.getId());
    }

    private DiscountApprovalRequest khoa(TenantUserPrincipal p, String id) {
        Long rid = parseId(id);
        DiscountApprovalRequest r = rid == null ? null : em.find(DiscountApprovalRequest.class, rid,
                LockModeType.PESSIMISTIC_WRITE);
        if (r == null || !Objects.equals(r.getTenantId(), p.getActiveTenantId()) || !thay(p, r)) {
            throw ProblemException.notFound("Không tìm thấy yêu cầu duyệt giảm.");
        }
        if (!"pending".equals(r.getStatus())) {
            throw new ProblemException(409, "Yêu cầu này đã được xử lý (" + trangThaiRa(r.getStatus()) + ").",
                    null, "INVALID_TRANSITION");
        }
        return r;
    }

    private void kiemNguoiQuyet(TenantUserPrincipal p, DiscountApprovalRequest r) {
        if (Objects.equals(r.getRequestedBy(), p.getUserId())) {
            throw new ProblemException(403, "Người duyệt phải khác người lập yêu cầu.", null,
                    "SELF_APPROVAL_NOT_ALLOWED");
        }
        if (!duocQuyet(p, r.getBranchId(), r.getRequiredLevel())) {
            throw new ProblemException(403, L2.equals(r.getRequiredLevel())
                    ? "Yêu cầu cấp L2 (vượt 15%) cần Ban điều hành duyệt (DISCOUNT_APPROVE_L2)."
                    : "Cần quyền DISCOUNT_APPROVE_L1 tại CLB của đơn.");
        }
    }

    private boolean duocQuyet(TenantUserPrincipal p, Long branchId, String cap) {
        boolean l2 = permissionEvaluator.hasPermission(p, MaQuyenSrs.DISCOUNT_APPROVE_L2, branchId);
        if (L2.equals(cap)) return l2;
        return l2 || permissionEvaluator.hasPermission(p, MaQuyenSrs.DISCOUNT_APPROVE_L1, branchId);
    }

    private boolean thay(TenantUserPrincipal p, DiscountApprovalRequest r) {
        return Objects.equals(r.getRequestedBy(), p.getUserId()) || duocQuyet(p, r.getBranchId(), L1);
    }

    private void quyet(DiscountApprovalRequest r, Long userId, String status, String ghiChu) {
        r.setStatus(status);
        r.setDecidedBy(userId);
        r.setDecidedAt(OffsetDateTime.now());
        r.setDecisionNote(ghiChu);
        repository.saveAndFlush(r);
    }

    private void huy(DiscountApprovalRequest r, Long actorUserId, String ghiChu, boolean daDuyet) {
        String note = daDuyet && r.getDecidedBy() != null
                ? ghiChu + " (trước đó đã duyệt bởi người dùng #" + r.getDecidedBy() + ")" : ghiChu;
        Long nguoi = actorUserId != null ? actorUserId : r.getRequestedBy();
        r.setStatus("cancelled");
        r.setDecidedBy(nguoi);
        r.setDecidedAt(OffsetDateTime.now());
        r.setDecisionNote(note);
        repository.save(r);
        Map<String, Object> sau = new LinkedHashMap<>();
        sau.put("status", "cancelled");
        sau.put("lyDo", note);
        if (actorUserId != null) {
            auditService.log("DiscountApprovalRequest", r.getId(), "DISCOUNT_CANCEL",
                    daDuyet ? "approved" : "pending", sau, r.getBranchId());
        } else {
            auditService.logHeThong(r.getTenantId(), "DiscountApprovalRequest", r.getId(), "DISCOUNT_CANCEL",
                    daDuyet ? "approved" : "pending", sau);
        }
    }

    // ════════════════════════════════════════════════════════════════════
    // Đọc
    // ════════════════════════════════════════════════════════════════════

    /**
     * Hàng chờ / lịch sử. Người có L1 hoặc L2 tại CLB thấy mọi yêu cầu của CLB đó; người khác chỉ thấy
     * yêu cầu do chính mình lập.
     *
     * @param trangThai {@code cho-duyet} (mặc định) | {@code da-duyet} | {@code tu-choi} | {@code da-huy} |
     *                  {@code tat-ca}
     */
    @Transactional(readOnly = true)
    public List<GiamTayViews.YeuCau> danhSach(String locationId, String trangThai) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        String tt = gon(trangThai);
        String loc = tt == null ? "pending" : switch (tt) {
            case "cho-duyet", "pending" -> "pending";
            case "da-duyet", "approved" -> "approved";
            case "tu-choi", "rejected" -> "rejected";
            case "da-huy", "cancelled" -> "cancelled";
            case "tat-ca" -> "";
            default -> throw ProblemException.field(400, "Trạng thái không hợp lệ.", "trangThai",
                    "Chọn cho-duyet, da-duyet, tu-choi, da-huy hoặc tat-ca.");
        };
        String locStr = gon(locationId);
        long clb = 0;
        if (locStr != null) {
            Long v = parseId(locStr);
            if (v == null) throw ProblemException.field(400, "CLB không hợp lệ.", "locationId", "CLB không hợp lệ.");
            clb = v;
        }
        List<Long> clbDuyet = new ArrayList<>();
        for (Object o : em.createNativeQuery("select id from branches where tenant_id = :t order by id")
                .setParameter("t", p.getActiveTenantId()).getResultList()) {
            long b = ((Number) o).longValue();
            if (duocQuyet(p, b, L1)) clbDuyet.add(b);
        }
        @SuppressWarnings("unchecked")
        List<Object> ids = em.createNativeQuery("""
                        select r.id from discount_approval_requests r
                         where r.tenant_id = :t
                           and (r.branch_id in (:ds) or r.requested_by = :u)
                           and (:loc = '' or r.status = :loc)
                           and (:b = 0 or r.branch_id = :b)
                         order by r.requested_at desc, r.id desc
                         limit 200
                        """)
                .setParameter("t", p.getActiveTenantId())
                .setParameter("ds", clbDuyet.isEmpty() ? List.of(-1L) : clbDuyet)
                .setParameter("u", p.getUserId()).setParameter("loc", loc).setParameter("b", clb)
                .getResultList();
        return doc(p, ids.stream().map(o -> ((Number) o).longValue()).toList());
    }

    /** Tình trạng + yêu cầu mới nhất của một hợp đồng. */
    @Transactional(readOnly = true)
    public GiamTayViews.CuaHopDong cuaHopDong(Long contractId) {
        TenantUserPrincipal p = TenantContext.getCurrentPrincipal();
        @SuppressWarnings("unchecked")
        List<Object[]> hd = em.createNativeQuery(
                        "select k.order_id, o.branch_id from contracts k join orders o on o.tenant_id = k.tenant_id "
                                + "and o.id = k.order_id where k.tenant_id = :t and k.id = :k")
                .setParameter("t", p.getActiveTenantId()).setParameter("k", contractId).getResultList();
        if (hd.isEmpty()) throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        long orderId = ((Number) hd.getFirst()[0]).longValue();
        long branchId = ((Number) hd.getFirst()[1]).longValue();
        boolean xem = permissionEvaluator.hasPermission(p, "CONTRACT_VIEW", branchId)
                || permissionEvaluator.hasPermission(p, "ORDER_CREATE", branchId)
                || permissionEvaluator.hasPermission(p, "SALES_WRITE", branchId)
                || duocQuyet(p, branchId, L1);
        if (!xem) throw ProblemException.notFound("Không tìm thấy hợp đồng.");
        TinhTrang tt = tinhTrang(p.getActiveTenantId(), orderId);
        List<DiscountApprovalRequest> ds =
                repository.findByTenantIdAndOrderIdOrderByRequestedAtDesc(p.getActiveTenantId(), orderId);
        GiamTayViews.YeuCau moiNhat = ds.isEmpty() ? null : doc(p, List.of(ds.getFirst().getId())).getFirst();
        return new GiamTayViews.CuaHopDong(tinhTrangRa(tt), moiNhat);
    }

    private GiamTayViews.YeuCau motYeuCau(TenantUserPrincipal p, long id) {
        em.flush();
        List<GiamTayViews.YeuCau> ds = doc(p, List.of(id));
        if (ds.isEmpty()) throw ProblemException.notFound("Không tìm thấy yêu cầu duyệt giảm.");
        return ds.getFirst();
    }

    private static final String SQL_YEU_CAU = """
            select r.id, r.status, r.order_id, k.id, k.contract_no, c.full_name, r.branch_id, b.name,
                   r.base_amount, r.requested_amount, r.requested_rate, r.other_discount_amount, r.required_level,
                   r.reason, r.requested_by, coalesce(e1.full_name, u1.login), r.requested_at,
                   r.decided_by, coalesce(e2.full_name, u2.login), r.decided_at, r.decision_note,
                   r.pricing_fingerprint,
                   (select d.pricing_fingerprint from contract_discounts d
                     where d.tenant_id = r.tenant_id and d.order_id = r.order_id and d.source = 'manual'),
                   (select d.source_discount from contract_discounts d
                     where d.tenant_id = r.tenant_id and d.order_id = r.order_id and d.source = 'manual')
              from discount_approval_requests r
              join orders o on o.tenant_id = r.tenant_id and o.id = r.order_id
              left join customers c on c.tenant_id = o.tenant_id and c.id = o.customer_id
              left join contracts k on k.tenant_id = r.tenant_id and k.order_id = r.order_id
              join branches b on b.tenant_id = r.tenant_id and b.id = r.branch_id
              join users u1 on u1.tenant_id = r.tenant_id and u1.id = r.requested_by
              left join employees e1 on e1.tenant_id = u1.tenant_id and e1.id = u1.employee_id
              left join users u2 on u2.tenant_id = r.tenant_id and u2.id = r.decided_by
              left join employees e2 on e2.tenant_id = u2.tenant_id and e2.id = u2.employee_id
             where r.tenant_id = :t and r.id in (:ids)
            """;

    private List<GiamTayViews.YeuCau> doc(TenantUserPrincipal p, List<Long> ids) {
        if (ids.isEmpty()) return List.of();
        Map<Long, GiamTayViews.YeuCau> theoId = new HashMap<>();
        Map<String, Boolean> quyenTheoClb = new HashMap<>();
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery(SQL_YEU_CAU)
                .setParameter("t", p.getActiveTenantId()).setParameter("ids", ids).getResultList();
        for (Object[] r : rows) {
            long id = ((Number) r[0]).longValue();
            String status = (String) r[1];
            long branch = ((Number) r[6]).longValue();
            String cap = (String) r[12];
            long nguoiLap = ((Number) r[14]).longValue();
            boolean cho = "pending".equals(status);
            boolean duoc = cho && nguoiLap != p.getUserId()
                    && quyenTheoClb.computeIfAbsent(branch + ":" + cap, k -> duocQuyet(p, branch, cap));
            boolean conHieuLuc = r[21] != null && r[21].equals(r[22]) && r[23] != null
                    && new BigDecimal(r[23].toString()).compareTo(new BigDecimal(r[9].toString())) == 0;
            theoId.put(id, new GiamTayViews.YeuCau(
                    String.valueOf(id),
                    r[3] == null ? null : String.valueOf(((Number) r[3]).longValue()),
                    (String) r[4],
                    String.valueOf(((Number) r[2]).longValue()),
                    (String) r[5],
                    String.valueOf(branch), (String) r[7],
                    vnd(r[8]), vnd(r[9]), new BigDecimal(r[10].toString()).doubleValue(), vnd(r[11]),
                    cap, (String) r[13], trangThaiRa(status),
                    new GiamTayViews.Nguoi(String.valueOf(nguoiLap), (String) r[15]),
                    iso(r[16]),
                    r[17] == null ? null : new GiamTayViews.Nguoi(String.valueOf(((Number) r[17]).longValue()),
                            (String) r[18]),
                    iso(r[19]), (String) r[20],
                    duoc, cho && nguoiLap == p.getUserId(), conHieuLuc));
        }
        List<GiamTayViews.YeuCau> ra = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(ids)) {
            GiamTayViews.YeuCau v = theoId.get(id);
            if (v != null) ra.add(v);
        }
        return ra;
    }

    // ════════════════════════════════════════════════════════════════════
    // Trợ giúp
    // ════════════════════════════════════════════════════════════════════

    /** Yêu cầu khớp báo giá: cùng vân tay VÀ cùng số tiền giảm tay. */
    private static boolean khop(DiscountApprovalRequest r, ContractDiscount d) {
        return Objects.equals(r.getPricingFingerprint(), d.getPricingFingerprint())
                && r.getRequestedAmount() != null && d.getSourceDiscount() != null
                && r.getRequestedAmount().compareTo(d.getSourceDiscount()) == 0;
    }

    private static TinhTrang trangThai(String status) {
        return switch (status) {
            case "pending" -> TinhTrang.CHO_DUYET;
            case "approved" -> TinhTrang.DA_DUYET;
            case "rejected" -> TinhTrang.TU_CHOI;
            default -> TinhTrang.KHONG_CAN;
        };
    }

    /** Từ vựng FE của {@link TinhTrang} (HopDongViews.duyetGiamTay dùng cùng bộ). */
    public static String tinhTrangRa(TinhTrang tt) {
        return switch (tt) {
            case KHONG_CAN -> "khong-can";
            case CHO_DUYET -> "cho-duyet";
            case DA_DUYET -> "da-duyet";
            case TU_CHOI -> "tu-choi";
        };
    }

    static String trangThaiRa(String status) {
        return switch (status) {
            case "pending" -> "cho-duyet";
            case "approved" -> "da-duyet";
            case "rejected" -> "tu-choi";
            default -> "da-huy";
        };
    }

    private Long hopDongCuaDon(Long tenantId, Long orderId) {
        List<?> r = em.createNativeQuery("select id from contracts where tenant_id = :t and order_id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        return r.isEmpty() ? null : ((Number) r.getFirst()).longValue();
    }

    private Long clbCuaDon(Long tenantId, Long orderId) {
        List<?> r = em.createNativeQuery("select branch_id from orders where tenant_id = :t and id = :o")
                .setParameter("t", tenantId).setParameter("o", orderId).getResultList();
        return r.isEmpty() ? null : ((Number) r.getFirst()).longValue();
    }

    private static TenantUserPrincipal hienTaiNeuCo() {
        try {
            return TenantContext.getCurrentPrincipal();
        } catch (IllegalStateException e) {
            return null; // job hệ thống
        }
    }

    private static String gon(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static Long parseId(String s) {
        try {
            return s == null ? null : Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long vnd(Object v) {
        return v == null ? 0L : new BigDecimal(v.toString()).setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static String iso(Object t) {
        if (t == null) return null;
        if (t instanceof OffsetDateTime o) return ISO_UTC.format(o);
        if (t instanceof java.time.Instant i) return ISO_UTC.format(i);
        if (t instanceof java.sql.Timestamp ts) return ISO_UTC.format(ts.toInstant());
        return t.toString();
    }
}
