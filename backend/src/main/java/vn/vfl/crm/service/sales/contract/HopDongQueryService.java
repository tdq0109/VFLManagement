package vn.vfl.crm.service.sales.contract;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.dto.sales.HopDongViews;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.sales.Contract;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.ContractDocument;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.exception.ResourceNotFoundException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.EffectiveGrant;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.security.authorization.ScopeLevel;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.*;

/**
 * Đọc hợp đồng: danh sách và chi tiết.
 *
 * <h2>Phạm vi lấy từ grant, không từ tên vai trò</h2>
 *
 * Hợp đồng nằm ở CLB bán. Người chỉ có quyền tại CLB A không được thấy hợp đồng của CLB B —
 * kể cả trong danh sách, vì một dòng danh sách đã lộ tên khách và số tiền.
 *
 * <h2>Tiền hiển thị theo quyền</h2>
 *
 * Không có {@code MEMBER_FINANCE_READ} / {@code FINANCE_WRITE} thì phần phiếu thu và nguồn
 * giảm bị bỏ khỏi phản hồi — <strong>không gửi rồi để frontend ẩn bằng CSS</strong>. Dữ liệu
 * đã rời khỏi server là dữ liệu đã lộ.
 */
@Service
@RequiredArgsConstructor
public class HopDongQueryService {

    /**
     * Ai được nhìn thấy hợp đồng.
     *
     * <p>Mã chính là {@code CONTRACT_VIEW} (V14); {@code ORDER_CREATE} và {@code SALES_WRITE}
     * là hai mã CŨ được chấp nhận trong giai đoạn chuyển đổi, vì V14 không cấp mã mới cho ai
     * và đòi mã mới ngay sẽ tắt màn Hợp đồng cho tất cả mọi người. Xem {@link QuyenHopDong}.
     */
    private static final Set<String> QUYEN_DOC = Set.copyOf(QuyenHopDong.XEM);
    /** Ai được nhìn thấy tiền trên hợp đồng. */
    private static final Set<String> QUYEN_TIEN =
            Set.of("FINANCE_WRITE", "MEMBER_FINANCE_READ", "PAYMENT_COLLECT", "PAYMENT_CONFIRM");

    private static final Map<String, String> PHUONG_THUC_RA = Map.of(
            "cash", "tien-mat",
            "bank_transfer", "chuyen-khoan",
            "card", "the");

    private final ContractRepository contractRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemParticipantRepository orderItemParticipantRepository;
    private final PaymentRepository paymentRepository;
    private final ContractDiscountRepository discountRepository;
    private final MemberRepository memberRepository;
    private final vn.vfl.crm.repository.MembershipRepository membershipRepository;
    private final ContractDocumentRepository documentRepository;
    private final PermissionEvaluator permissionEvaluator;

    @Transactional(readOnly = true)
    public HopDongViews.Paged<HopDongViews.HopDong> list(int page, int pageSize, String search,
                                                         String trangThai, String locationId) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        PhamVi phamVi = phamVi(principal);

        Page<Contract> trang = contractRepository.search(
                tenantId,
                phamVi.tenantWide(),
                phamVi.branchIdsOrSentinel(),
                workflowTu(trangThai),
                locationId == null || locationId.isBlank() ? null : Long.valueOf(locationId.trim()),
                search == null || search.isBlank() ? null : search.trim(),
                PageRequest.of(Math.max(0, page - 1), Math.min(Math.max(pageSize, 1), 100)));

        List<HopDongViews.HopDong> items = trang.getContent().stream()
                .map(c -> dung(c, principal))
                .toList();
        return new HopDongViews.Paged<>(items, page, pageSize,
                trang.getTotalElements(), trang.getTotalPages());
    }

    @Transactional(readOnly = true)
    public HopDongViews.HopDong detail(Long id) {
        return dung(napDeDoc(id), TenantContext.getCurrentPrincipal());
    }

    /**
     * Hợp đồng mà người đang gọi được xem — cùng luật với {@link #detail}. Dùng chung cho mọi
     * đường đọc khác của hợp đồng (tải PDF, xem trước) để không nơi nào tự viết lại phép kiểm.
     *
     * @throws ResourceNotFoundException khi không tồn tại HOẶC ngoài phạm vi xem
     */
    @Transactional(readOnly = true)
    public Contract napDeDoc(Long id) {
        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        Long tenantId = principal.getActiveTenantId();
        Contract c = contractRepository.findByTenantIdAndId(tenantId, id)
                .orElseThrow(() -> new ResourceNotFoundException("Contract", id));

        Long branchId = c.getOrder() == null || c.getOrder().getBranch() == null
                ? null : c.getOrder().getBranch().getId();
        boolean duocDoc = QUYEN_DOC.stream()
                .anyMatch(q -> permissionEvaluator.hasPermission(principal, q, branchId));
        if (!duocDoc) {
            /* 404 chứ không 403: trả 403 cho một ID ngoài phạm vi là xác nhận rằng hợp đồng
               đó tồn tại. Người không được xem thì không nên biết cả điều đó. */
            throw new ResourceNotFoundException("Contract", id);
        }
        return c;
    }

    // ════════════════════════════════════════════════════════════════════
    // Dựng DTO
    // ════════════════════════════════════════════════════════════════════

    private HopDongViews.HopDong dung(Contract c, TenantUserPrincipal principal) {
        Order o = c.getOrder();
        Long branchId = o != null && o.getBranch() != null ? o.getBranch().getId() : null;
        boolean thayTien = QUYEN_TIEN.stream()
                .anyMatch(q -> permissionEvaluator.hasPermission(principal, q, branchId));

        List<OrderItem> items = o == null ? List.of() : orderItemRepository.findByOrderId(o.getId());
        List<Payment> payments = o == null ? List.of() : paymentRepository.findByOrderId(o.getId());
        boolean coPhieuChoXacMinh = payments.stream()
                .anyMatch(p -> "pending".equals(p.getStatus()) && "receipt".equals(p.getDirection()));

        /* Hợp đồng đã cấp gói nhưng còn gói chưa sống → frontend hiện "Chờ kích hoạt" thay vì
           "Đã ký". Xem TrangThaiHopDong.choFrontend. */
        /* Nạp MỘT lần rồi dùng cho cả cờ chờ kích hoạt lẫn danh sách link sang gói — hai câu
           hỏi trên cùng dữ liệu, không nên hỏi DB hai lượt. */
        List<vn.vfl.crm.entity.membership.Membership> goi = items.stream()
                .flatMap(i -> membershipRepository.findByOrderItemId(i.getId()).stream())
                .toList();
        /* `scheduled` KHÔNG phải đang chờ kích hoạt: nó đã được quyết định xong, chỉ chưa tới
           ngày. Xếp nó vào "chờ kích hoạt" sẽ giữ hợp đồng ở "Chờ kích hoạt" suốt cho tới ngày
           bắt đầu — trong khi thực tế không còn gì cho ai làm, và người bán sẽ đi tìm một nút
           không tồn tại. */
        boolean coGoiChoKichHoat = goi.stream()
                .anyMatch(m -> !"active".equals(m.getStatus())
                        && !"scheduled".equals(m.getStatus())
                        && !"cancelled".equals(m.getStatus()));
        List<HopDongViews.GoiDaCap> goiDaCap = goi.stream()
                .map(m -> new HopDongViews.GoiDaCap(
                        String.valueOf(m.getId()), m.getMembershipNo(), m.getStatus()))
                .toList();

        Customer khach = o == null ? null : o.getCustomer();
        String hoiVienId = khach == null ? null
                : memberRepository.findByTenantIdAndCustomerId(c.getTenant().getId(), khach.getId())
                        .map(m -> String.valueOf(m.getId())).orElse(null);

        ContractDiscount giam = !thayTien || o == null ? null
                : discountRepository.findByTenantIdAndOrderId(c.getTenant().getId(), o.getId())
                        .orElse(null);

        return new HopDongViews.HopDong(
                String.valueOf(c.getId()),
                c.getContractNo(),
                c.getContractType(),
                hoiVienId,
                khach == null ? null : String.valueOf(khach.getId()),
                khach == null ? null : khach.getFullName(),
                khach == null ? null : khach.getPhone(),
                branchId == null ? null : String.valueOf(branchId),
                o != null && o.getBranch() != null ? o.getBranch().getName() : null,
                c.getCreatedBy() == null ? null : String.valueOf(c.getCreatedBy()),
                null,
                items.stream().map(this::dong).toList(),
                giam == null ? null : khuyenMai(giam),
                giam == null ? (thayTien ? "none" : null) : giam.getSource(),
                giam == null || giam.getPromotion() == null ? null
                        : String.valueOf(giam.getPromotion().getId()),
                giam == null || !"manual".equals(giam.getSource()) ? null
                        : giam.getSourceDiscount().toPlainString(),
                giam == null ? null : giam.getManualReason(),
                giam == null ? null : giam.getPricingFingerprint(),
                // Không có quyền tiền: danh sách phiếu thu là RỖNG, không phải bị ẩn ở client.
                thayTien ? payments.stream().map(this::thanhToan).toList() : List.of(),
                TrangThaiHopDong.choFrontend(c.getWorkflowStatus(), coPhieuChoXacMinh,
                        coGoiChoKichHoat),
                iso(c.getCreatedAt()),
                iso(hieuLucTu(c, goi)),
                iso(hieuLucDen(c, goi)),
                iso(c.getIssuedAt()),
                iso(c.getSignedAt()),
                chuKy(c),
                null,
                null,
                null,
                List.of(),
                TrangThaiHopDong.hanhDongChoPhep(c.getWorkflowStatus()),
                goiDaCap,
                taiLieu(c));
    }

    /**
     * Hiệu lực của hợp đồng SINH RA lúc hoàn tất: trước đó không có ngày nào để hiện.
     *
     * <p>Từ = ngày bắt đầu sớm nhất của các gói đã quyết định — cũng là lúc hoàn tất, vì gói
     * kích hoạt cùng lúc hợp đồng đóng; gói hẹn ngày (P02 REQUESTED_DATE) thì là ngày hẹn. Không
     * gói nào có ngày thì lấy chính mốc hoàn tất.
     */
    private static OffsetDateTime hieuLucTu(Contract c,
                                            List<vn.vfl.crm.entity.membership.Membership> goi) {
        if (!ContractWorkflow.COMPLETED.equals(c.getWorkflowStatus())) return null;
        return goi.stream()
                .map(vn.vfl.crm.entity.membership.Membership::getValidFrom)
                .filter(java.util.Objects::nonNull)
                .min(OffsetDateTime::compareTo)
                .orElse(c.getCompletedAt());
    }

    /** Đến = ngày hết hạn muộn nhất của các gói; chỉ khi đã hoàn tất. */
    private static OffsetDateTime hieuLucDen(Contract c,
                                             List<vn.vfl.crm.entity.membership.Membership> goi) {
        if (!ContractWorkflow.COMPLETED.equals(c.getWorkflowStatus())) return null;
        return goi.stream()
                .map(vn.vfl.crm.entity.membership.Membership::getValidUntil)
                .filter(java.util.Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(null);
    }

    private HopDongViews.DongHopDong dong(OrderItem i) {
        long niemYet = vnd(i.getUnitPriceGross());
        long thanhTien = vnd(i.getGrossAmount());
        int sl = i.getQuantity() == null ? 1 : i.getQuantity();
        return new HopDongViews.DongHopDong(
                i.getProductVersion() == null || i.getProductVersion().getProduct() == null ? null
                        : String.valueOf(i.getProductVersion().getProduct().getId()),
                i.getProductVersion() == null ? null : String.valueOf(i.getProductVersion().getId()),
                i.getDescriptionSnapshot(),
                niemYet,
                i.getProductVersion() == null || i.getProductVersion().getFloorPriceGross() == null
                        ? 0 : vnd(i.getProductVersion().getFloorPriceGross()),
                // Đơn giá thực bán = thành tiền / số lượng, tức đã trừ mọi khoản giảm phân bổ
                // về dòng. Lấy unitPriceGross sẽ hiện giá niêm yết và mâu thuẫn với thành tiền.
                sl == 0 ? thanhTien : thanhTien / sl,
                sl,
                i.getProductVersion() == null || i.getProductVersion().getMaxParticipants() == null
                        ? 1 : i.getProductVersion().getMaxParticipants(),
                orderItemParticipantRepository
                        .findByTenantIdAndOrderItemIdOrderBySeatNoAsc(
                                TenantContext.getCurrentTenantId(), i.getId())
                        .stream()
                        .map(p -> new HopDongViews.NguoiThamGia(
                                String.valueOf(p.getCustomer().getId()),
                                p.getCustomer().getFullName(),
                                p.getCustomer().getPhone(),
                                p.getRelationshipLabel()))
                        .toList());
    }

    /** Bản PDF đã lưu — chỉ siêu dữ liệu, không kéo nội dung tệp. */
    private List<HopDongViews.TaiLieuHopDong> taiLieu(Contract c) {
        return documentRepository.findByTenantIdAndContractIdAndAddendumIdIsNullOrderByIdAsc(c.getTenant().getId(), c.getId())
                .stream()
                .map(d -> new HopDongViews.TaiLieuHopDong(
                        ContractDocument.SIGNED.equals(d.getKind()) ? "da-ky" : "phat-hanh",
                        d.getFileName(),
                        d.getSizeBytes() == null ? 0 : d.getSizeBytes(),
                        d.getSha256(),
                        iso(d.getCreatedAt()),
                        Boolean.TRUE.equals(d.getReprinted())))
                .toList();
    }

    private HopDongViews.KhuyenMaiApDung khuyenMai(ContractDiscount d) {
        if (!"program".equals(d.getSource())) return null;
        return new HopDongViews.KhuyenMaiApDung(
                d.getPromotion() == null ? null : String.valueOf(d.getPromotion().getId()),
                d.getPromotionCodeSnapshot(),
                d.getPromotionNameSnapshot(),
                "percent".equals(d.getPromotionKindSnapshot()) ? "phan-tram" : "so-tien",
                d.getPromotionValueSnapshot() == null ? 0 : d.getPromotionValueSnapshot().doubleValue());
    }

    private HopDongViews.ThanhToanHopDong thanhToan(Payment p) {
        return new HopDongViews.ThanhToanHopDong(
                String.valueOf(p.getId()),
                vnd(p.getAmount()),
                PHUONG_THUC_RA.getOrDefault(p.getMethod(), p.getMethod()),
                iso(p.getPaidAt()),
                p.getReceivedBy() == null ? null : String.valueOf(p.getReceivedBy().getId()),
                null,
                p.getNotes(),
                // 'void' là cờ trên phiếu, không phải xoá dòng: sổ tiền là append-only.
                "void".equals(p.getStatus()),
                null,
                // Chỉ 'confirmed' mới là tiền đã về. 'pending' là phiếu đã ghi, chưa ai xác minh.
                "confirmed".equals(p.getStatus()));
    }

    private HopDongViews.ChuKyHopDong chuKy(Contract c) {
        if (c.getSignedAt() == null || c.getSignatureRef() == null) return null;
        return new HopDongViews.ChuKyHopDong(c.getSignatureRef(), iso(c.getSignedAt()), null);
    }

    // ════════════════════════════════════════════════════════════════════
    // Phạm vi và tiện ích
    // ════════════════════════════════════════════════════════════════════

    private record PhamVi(boolean tenantWide, Set<Long> branchIds) {
        /** {@code IN ()} không phải SQL hợp lệ — rỗng phải thành một giá trị không khớp gì. */
        Collection<Long> branchIdsOrSentinel() {
            return branchIds.isEmpty() ? List.of(-1L) : branchIds;
        }
    }

    private PhamVi phamVi(TenantUserPrincipal principal) {
        List<EffectiveGrant> grants = permissionEvaluator.resolveEffectiveGrants(principal);
        boolean tenantWide = grants.stream()
                .anyMatch(g -> g.scopeLevel() == ScopeLevel.TENANT
                        && QUYEN_DOC.contains(g.permissionCode()));
        Set<Long> branchIds = new HashSet<>();
        for (EffectiveGrant g : grants) {
            if (g.scopeLevel() == ScopeLevel.BRANCH && g.branchId() != null
                    && QUYEN_DOC.contains(g.permissionCode())) {
                branchIds.add(g.branchId());
            }
        }
        return new PhamVi(tenantWide, branchIds);
    }

    private static String workflowTu(String trangThaiFe) {
        if (trangThaiFe == null || trangThaiFe.isBlank()) return null;
        return switch (trangThaiFe.trim()) {
            case TrangThaiHopDong.BAO_GIA -> ContractWorkflow.DRAFT;
            case TrangThaiHopDong.CHO_THU_TIEN, TrangThaiHopDong.CHO_XAC_MINH ->
                    ContractWorkflow.AWAITING_PAYMENT;
            case TrangThaiHopDong.DA_PHAT_HANH -> ContractWorkflow.ISSUED;
            case TrangThaiHopDong.DA_KY -> ContractWorkflow.SIGNED;
            case TrangThaiHopDong.DANG_HIEU_LUC -> ContractWorkflow.COMPLETED;
            case TrangThaiHopDong.DA_HUY -> ContractWorkflow.VOID;
            default -> null;
        };
    }

    private static long vnd(BigDecimal v) {
        return v == null ? 0 : v.setScale(0, RoundingMode.HALF_UP).longValue();
    }

    private static String iso(OffsetDateTime t) {
        return t == null ? null : t.toString();
    }
}
