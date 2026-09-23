package vn.vfl.crm.service.sales;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.exception.FieldValidationException;
import vn.vfl.crm.dto.sales.*;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ProductVersionRepository productVersionRepository;
    private final AuditService auditService;
    private final vn.vfl.crm.service.sales.pricing.PromotionEligibilityService promotionEligibility;
    private final vn.vfl.crm.service.sales.contract.ContractDiscountService contractDiscountService;
    private final vn.vfl.crm.security.authorization.PermissionEvaluator permissionEvaluator;
    private final vn.vfl.crm.repository.PromotionRepository promotionRepository;

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SALES_WRITE')")
    public OrderResponse createOrder(CreateOrderRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = new Tenant();
        tenant.setId(tenantId);

        // Generate order number
        Integer maxSeq = orderRepository.findMaxOrderNoSequence(tenantId);
        int nextSeq = (maxSeq != null ? maxSeq : 0) + 1;
        String orderNo = String.format("ORD-%05d", nextSeq);

        Branch branch = new Branch();
        branch.setId(req.getBranchId());
        Customer customer = new Customer();
        customer.setId(req.getCustomerId());
        User createdBy = new User();
        createdBy.setId(TenantContext.getCurrentUserId());

        Order order = Order.builder()
                .tenant(tenant).orderNo(orderNo).branch(branch)
                .customer(customer).createdBy(createdBy)
                /* ck_orders_1 CHECK (channel IN ('contract','pos')). Mặc định cũ là
                   "in_store" — giá trị DB từ chối, nên mọi lần tạo đơn không truyền channel
                   đều hỏng. Đơn lập từ màn hợp đồng là kênh 'contract'. */
                .channel(kenhHopLe(req.getChannel()))
                .status("draft").notes(req.getNotes())
                .build();

        if (req.getLeadId() != null) {
            Lead lead = new Lead();
            lead.setId(req.getLeadId());
            order.setLead(lead);
        }

        order = orderRepository.save(order);

        /* Khoản giảm CẤP HỢP ĐỒNG được tính trước, bằng CÙNG bộ tính mà preview dùng.
           Kết quả cho ra phần phân bổ xuống từng dòng, cộng vào discount_amount của dòng đó.
           Tính lại ở đây chứ không tin số FE gửi: preview chỉ là thứ người dùng đã NHÌN thấy,
           không phải thứ được ghi. */
        KhoanGiamHopDong giamHopDong = tinhGiamCapHopDong(req, tenant, branch);

        // Create order items with price snapshot
        List<OrderItem> items = new ArrayList<>();
        int lineNo = 0;
        for (OrderItemRequest itemReq : req.getItems()) {
            lineNo++;
            ProductVersion pv = productVersionRepository.findById(itemReq.getProductVersionId())
                    .orElseThrow(() -> new IllegalArgumentException("ProductVersion not found: " + itemReq.getProductVersionId()));

            int qty = itemReq.getQuantity() != null ? itemReq.getQuantity() : 1;
            BigDecimal unitPrice = pv.getListPriceGross();
            BigDecimal discRate = itemReq.getDiscountRate() != null ? itemReq.getDiscountRate() : BigDecimal.ZERO;
            BigDecimal discAmt = itemReq.getDiscountAmount() != null ? itemReq.getDiscountAmount() : BigDecimal.ZERO;
            // Phần khoản giảm cấp hợp đồng rơi vào dòng này.
            discAmt = discAmt.add(giamHopDong.phanBoCuaDong(lineNo));
            BigDecimal taxRate = pv.getTaxRate();

            // Money, as the schema defines it. Two invariants are enforced by CHECK
            // constraints on order_items, and the previous arithmetic broke both:
            //
            //   ck_order_items_7  gross = round(qty * unit_price_gross * (1 - discount_rate), 2)
            //                             - discount_amount
            //   ck_order_items_6  gross = net + tax
            //
            // GROSS IS TAX-INCLUSIVE. The column is list_price_gross and ck_6 says gross is
            // the whole of it, so tax is EXTRACTED from gross, not added on top. The old code
            // computed tax = gross * rate and then net = gross + tax, which inverted the model:
            // it inflated the line total by the tax and reported a net larger than the gross.
            // Nothing caught it because no order item had ever been inserted into a database
            // that carries these constraints.
            //
            // discount_amount holds ONLY the absolute discount. Folding the percentage discount
            // into it as well (what the old code stored) double-counts under ck_7, which
            // applies discount_rate and discount_amount separately.
            BigDecimal rateFactor = BigDecimal.ONE.subtract(discRate);
            BigDecimal grossAfterRate = unitPrice
                    .multiply(BigDecimal.valueOf(qty))
                    .multiply(rateFactor)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal grossAfterDisc = grossAfterRate.subtract(discAmt);

            if (grossAfterDisc.signum() < 0) {
                // ck_order_items_5 forbids a negative line; refuse rather than write one.
                throw new FieldValidationException("items[" + (lineNo - 1) + "].discountAmount",
                        "Giảm giá vượt quá giá trị dòng hàng");
            }

            // tax = gross * rate / (1 + rate) — the tax contained in a tax-inclusive amount.
            BigDecimal taxAmount = taxRate.signum() == 0
                    ? BigDecimal.ZERO.setScale(2)
                    : grossAfterDisc.multiply(taxRate)
                            .divide(BigDecimal.ONE.add(taxRate), 2, RoundingMode.HALF_UP);
            // Derived by subtraction so gross = net + tax holds exactly, with no rounding drift.
            BigDecimal netAmount = grossAfterDisc.subtract(taxAmount);

            OrderItem item = OrderItem.builder()
                    .tenant(tenant).order(order).lineNo(lineNo)
                    .productVersion(pv)
                    .saleType(itemReq.getSaleType() != null ? itemReq.getSaleType() : "new")
                    .descriptionSnapshot(pv.getProduct().getName() + " v" + pv.getVersionNo())
                    .quantity(qty)
                    .unitPriceGross(unitPrice)
                    .discountRate(discRate)
                    .discountAmount(discAmt)
                    .discountReason(itemReq.getDiscountReason())
                    .taxRate(taxRate)
                    .grossAmount(grossAfterDisc)
                    .taxAmount(taxAmount)
                    .netAmount(netAmount)
                    .isGift(itemReq.getIsGift() != null ? itemReq.getIsGift() : false)
                    .giftDescription(itemReq.getGiftDescription())
                    .bonusSessions(itemReq.getBonusSessions() != null ? itemReq.getBonusSessions() : 0)
                    .bonusDays(itemReq.getBonusDays() != null ? itemReq.getBonusDays() : 0)
                    .bonusMonths(itemReq.getBonusMonths() != null ? itemReq.getBonusMonths() : 0)
                    .build();

            items.add(orderItemRepository.save(item));
        }

        /* Ghi nguồn giảm SAU khi các dòng đã có: unique index (tenant, order) là chỗ luật
           "một nguồn giảm mỗi hợp đồng" được thi hành, và bản ghi này là thứ chứng từ đọc lại
           chứ không tính ngược từ tiền. */
        giamHopDong.luu(order, TenantContext.getCurrentUserId(), contractDiscountService);

        auditService.log("Order", order.getId(), "CREATE", null, req, req.getBranchId());
        return toResponse(order, items);
    }

    // ═══════════════════════════════════════════════════════════════
    // Khoản giảm cấp hợp đồng
    // ═══════════════════════════════════════════════════════════════

    /** {@code ck_orders_1 CHECK (channel IN ('contract','pos'))}. */
    private static String kenhHopLe(String kenh) {
        return "pos".equals(kenh) ? "pos" : "contract";
    }

    /**
     * Kết quả tính khoản giảm cấp hợp đồng, kèm phần phân bổ xuống từng dòng.
     *
     * <p>{@code breakdown} null nghĩa là hợp đồng không có khoản giảm cấp hợp đồng nào — từng
     * dòng vẫn có thể hạ đơn giá, phần đó đã nằm ở {@code discountAmount} của chính dòng.
     */
    private record KhoanGiamHopDong(
            vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown breakdown,
            vn.vfl.crm.entity.product.Promotion promotion) {

        static KhoanGiamHopDong khong() {
            return new KhoanGiamHopDong(null, null);
        }

        BigDecimal phanBoCuaDong(int lineNo) {
            if (breakdown == null) return BigDecimal.ZERO;
            return breakdown.lines().stream()
                    .filter(l -> l.lineNo() == lineNo)
                    .map(vn.vfl.crm.service.sales.pricing.ContractPricing.LineBreakdown::allocatedDiscount)
                    .findFirst()
                    .orElse(BigDecimal.ZERO);
        }

        void luu(Order order, Long actorUserId,
                 vn.vfl.crm.service.sales.contract.ContractDiscountService service) {
            if (breakdown == null) return;
            service.chot(order, breakdown, null, promotion, actorUserId);
        }
    }

    /**
     * Tính khoản giảm cấp hợp đồng bằng CÙNG bộ tính mà {@code /contracts/preview} dùng.
     *
     * <h3>Tính lại, không tin số FE gửi</h3>
     *
     * Preview là thứ người dùng đã NHÌN thấy; nó không phải thứ được ghi. Giữa lúc xem và lúc
     * bấm lưu, chương trình có thể hết hạn hoặc bị sửa giá trị. Nên ở đây tính lại từ đầu rồi
     * so {@code quoteDigest}: khác nghĩa là con số trên màn không còn đúng, và ghi nó xuống là
     * ghi một giá không ai còn nhìn thấy.
     *
     * <h3>Quyền kiểm tại CLB bán</h3>
     *
     * {@code CONTRACT_DISCOUNT_MANUAL} và {@code PRODUCT_SET_FLOOR} được kiểm ở đây chứ không
     * chỉ ở màn: ẩn ô nhập trên giao diện không ngăn được một request gửi thẳng.
     */
    private KhoanGiamHopDong tinhGiamCapHopDong(CreateOrderRequest req, Tenant tenant, Branch branch) {
        var source = nguonGiam(req.getDiscountSource());
        if (source == vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.NONE
                && req.getPromotionId() == null && req.getManualAmount() == null) {
            return KhoanGiamHopDong.khong();
        }

        var principal = TenantContext.getCurrentPrincipal();
        Long tenantId = tenant.getId();
        Long branchId = branch.getId();

        List<vn.vfl.crm.service.sales.pricing.ContractPricing.Line> lines = new ArrayList<>();
        for (OrderItemRequest itemReq : req.getItems()) {
            ProductVersion pv = productVersionRepository.findById(itemReq.getProductVersionId())
                    .filter(v -> v.getTenant().getId().equals(tenantId))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "ProductVersion not found: " + itemReq.getProductVersionId()));
            int qty = itemReq.getQuantity() != null ? itemReq.getQuantity() : 1;
            BigDecimal niemYet = pv.getListPriceGross() == null ? BigDecimal.ZERO : pv.getListPriceGross();
            lines.add(new vn.vfl.crm.service.sales.pricing.ContractPricing.Line(
                    pv.getProduct().getId(), pv.getId(), qty,
                    niemYet, niemYet, pv.getFloorPriceGross(),
                    pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate()));
        }

        var program = source == vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.PROGRAM
                ? promotionEligibility.doc(tenantId, req.getPromotionId(), branchId,
                        vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType.NEW,
                        OffsetDateTime.now())
                : null;

        var pricingReq = new vn.vfl.crm.service.sales.pricing.ContractPricing.Request(
                branchId,
                vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType.NEW,
                lines,
                source,
                req.getPromotionId() == null ? null : Long.valueOf(req.getPromotionId().trim()),
                req.getManualAmount() == null || req.getManualAmount().isBlank()
                        ? null : new BigDecimal(req.getManualAmount().trim()).setScale(2, RoundingMode.HALF_UP),
                req.getManualReason(),
                permissionEvaluator.hasPermission(principal, "CONTRACT_DISCOUNT_MANUAL", branchId),
                permissionEvaluator.hasPermission(principal, "PRODUCT_SET_FLOOR", branchId));

        var breakdown = vn.vfl.crm.service.sales.pricing.ContractPricingCalculator
                .tinh(pricingReq, program);

        String digest = req.getQuoteDigest();
        if (digest != null && !digest.isBlank() && !digest.equals(breakdown.fingerprint())) {
            throw new vn.vfl.crm.exception.StateConflictException("QUOTE_CHANGED",
                    "Giá đã thay đổi so với lần xem trước. Xem lại bảng giá rồi lưu.");
        }

        var promotionEntity = program == null ? null
                : entityManagerPromotion(tenantId, program.id());
        return new KhoanGiamHopDong(breakdown, promotionEntity);
    }

    private vn.vfl.crm.entity.product.Promotion entityManagerPromotion(Long tenantId, Long promotionId) {
        return promotionRepository.findById(promotionId)
                .filter(p -> p.getTenant().getId().equals(tenantId))
                .orElse(null);
    }

    private static vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource nguonGiam(String raw) {
        if (raw == null || raw.isBlank()) {
            return vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.NONE;
        }
        return switch (raw.trim().toLowerCase()) {
            case "program" -> vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.PROGRAM;
            case "manual" -> vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.MANUAL;
            case "none" -> vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.NONE;
            default -> throw new vn.vfl.crm.exception.FieldValidationException("discountSource",
                    "Chỉ nhận none, program hoặc manual.");
        };
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SALES_WRITE')")
    public OrderResponse confirmOrder(Long orderId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        if (!"draft".equals(order.getStatus())) {
            throw new IllegalStateException("Only draft orders can be confirmed");
        }

        order.setStatus("confirmed");
        order.setSoldAt(OffsetDateTime.now());
        order = orderRepository.save(order);

        auditService.log("Order", order.getId(), "CONFIRM", "draft", "confirmed");
        return toResponse(order, orderItemRepository.findByOrderId(orderId));
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SALES_WRITE')")
    public OrderResponse cancelOrder(Long orderId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));

        order.setStatus("cancelled");
        order = orderRepository.save(order);
        auditService.log("Order", order.getId(), "CANCEL", null, null);
        return toResponse(order, orderItemRepository.findByOrderId(orderId));
    }

    @Transactional(readOnly = true)
    public OrderResponse getById(Long orderId) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));
        return toResponse(order, orderItemRepository.findByOrderId(orderId));
    }

    @Transactional(readOnly = true)
    public Page<OrderResponse> list(String status, Pageable pageable) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (status != null) {
            return orderRepository.findByTenantIdAndStatus(tenantId, status, pageable)
                    .map(o -> toResponse(o, orderItemRepository.findByOrderId(o.getId())));
        }
        return orderRepository.findByTenantId(tenantId, pageable)
                .map(o -> toResponse(o, orderItemRepository.findByOrderId(o.getId())));
    }

    private OrderResponse toResponse(Order o, List<OrderItem> items) {
        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalDisc = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        List<OrderResponse.OrderItemResponse> itemResponses = new ArrayList<>();
        for (OrderItem i : items) {
            totalGross = totalGross.add(i.getGrossAmount());
            totalDisc = totalDisc.add(i.getDiscountAmount());
            totalTax = totalTax.add(i.getTaxAmount());
            totalNet = totalNet.add(i.getNetAmount());

            itemResponses.add(OrderResponse.OrderItemResponse.builder()
                    .id(i.getId()).lineNo(i.getLineNo())
                    .productVersionId(i.getProductVersion().getId())
                    .saleType(i.getSaleType())
                    .descriptionSnapshot(i.getDescriptionSnapshot())
                    .quantity(i.getQuantity())
                    .unitPriceGross(i.getUnitPriceGross())
                    .discountRate(i.getDiscountRate())
                    .discountAmount(i.getDiscountAmount())
                    .discountReason(i.getDiscountReason())
                    .taxRate(i.getTaxRate())
                    .grossAmount(i.getGrossAmount())
                    .taxAmount(i.getTaxAmount())
                    .netAmount(i.getNetAmount())
                    .isGift(i.getIsGift())
                    .giftDescription(i.getGiftDescription())
                    .bonusSessions(i.getBonusSessions())
                    .bonusDays(i.getBonusDays())
                    .bonusMonths(i.getBonusMonths())
                    .build());
        }

        return OrderResponse.builder()
                .id(o.getId()).orderNo(o.getOrderNo())
                .branchId(o.getBranch().getId())
                .customerId(o.getCustomer() != null ? o.getCustomer().getId() : null)
                .leadId(o.getLead() != null ? o.getLead().getId() : null)
                .channel(o.getChannel()).status(o.getStatus())
                .notes(o.getNotes())
                .totalGross(totalGross).totalDiscount(totalDisc)
                .totalTax(totalTax).totalNet(totalNet)
                .soldAt(o.getSoldAt()).createdAt(o.getCreatedAt())
                .items(itemResponses)
                .build();
    }
}
