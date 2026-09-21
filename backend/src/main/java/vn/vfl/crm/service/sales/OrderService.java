package vn.vfl.crm.service.sales;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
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
                .channel(req.getChannel() != null ? req.getChannel() : "in_store")
                .status("draft").notes(req.getNotes())
                .build();

        if (req.getLeadId() != null) {
            Lead lead = new Lead();
            lead.setId(req.getLeadId());
            order.setLead(lead);
        }

        order = orderRepository.save(order);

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
            BigDecimal taxRate = pv.getTaxRate();

            BigDecimal grossBeforeDisc = unitPrice.multiply(BigDecimal.valueOf(qty));
            BigDecimal rateDisc = grossBeforeDisc.multiply(discRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal totalDisc = rateDisc.add(discAmt);
            BigDecimal grossAfterDisc = grossBeforeDisc.subtract(totalDisc);
            BigDecimal taxAmount = grossAfterDisc.multiply(taxRate).setScale(2, RoundingMode.HALF_UP);
            BigDecimal netAmount = grossAfterDisc.add(taxAmount);

            OrderItem item = OrderItem.builder()
                    .tenant(tenant).order(order).lineNo(lineNo)
                    .productVersion(pv)
                    .saleType(itemReq.getSaleType() != null ? itemReq.getSaleType() : "new")
                    .descriptionSnapshot(pv.getProduct().getName() + " v" + pv.getVersionNo())
                    .quantity(qty)
                    .unitPriceGross(unitPrice)
                    .discountRate(discRate)
                    .discountAmount(totalDisc)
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

        auditService.log("Order", order.getId(), "CREATE", null, req, req.getBranchId());
        return toResponse(order, items);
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
