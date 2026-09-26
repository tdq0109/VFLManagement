package vn.vfl.crm.service.sales;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import vn.vfl.crm.entity.sales.OrderItemParticipant;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.service.AuditService;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final OrderItemParticipantRepository orderItemParticipantRepository;
    private final vn.vfl.crm.service.membership.eligibility.ActivationPolicyProvider activationPolicyProvider;
    private final CustomerRepository customerRepository;
    private final ProductVersionRepository productVersionRepository;
    private final AuditService auditService;
    private final vn.vfl.crm.service.sales.pricing.PromotionEligibilityService promotionEligibility;
    private final vn.vfl.crm.service.sales.contract.ContractDiscountService contractDiscountService;
    private final vn.vfl.crm.security.authorization.PermissionEvaluator permissionEvaluator;
    private final vn.vfl.crm.repository.PromotionRepository promotionRepository;
    private final vn.vfl.crm.service.catalog.ProductReadinessService productReadiness;
    private final ContractDiscountRepository contractDiscountRepository;
    private final vn.vfl.crm.repository.LeadRepository leadRepository;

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

        if (req.getCustomerId() == null) {
            throw new vn.vfl.crm.exception.FieldValidationException("customerId", "Chọn khách hàng.");
        }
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
            order.setLead(leadChoDon(tenantId, req.getLeadId(), req.getCustomerId(), req.getBranchId()));
        }

        order = orderRepository.save(order);

        List<OrderItem> items = ghiDong(order, req, tenant, branch);

        auditService.log("Order", order.getId(), "CREATE", null, req, req.getBranchId());
        return toResponse(order, items);
    }

    /**
     * Sửa đơn của một hợp đồng NHÁP: thay toàn bộ dòng, người tham gia và nguồn giảm.
     *
     * <h3>Thay, không vá</h3>
     *
     * Dòng hàng mang tiền đã tính (gross/tax/net, phần phân bổ khoản giảm cấp hợp đồng) và bộ
     * tính chạy trên CẢ đơn: đổi một dòng là đổi phân bổ của mọi dòng khác và có thể đổi trần
     * 30%. Vá từng dòng sẽ phải tái hiện lại đúng phép tính đó; xoá rồi ghi lại bằng
     * {@link #ghiDong} là đi qua ĐÚNG đường mà lệnh tạo đi qua — cùng kiểm phiên bản giá, điều
     * kiện bán, ngày hẹn, trần giảm và {@code quoteDigest}.
     *
     * <p>Bên gọi chịu trách nhiệm chỉ gọi khi hợp đồng còn ở {@code draft} và CHƯA có phiếu thu
     * nào ({@code payment_allocations} trỏ vào dòng đơn). Hàm này không biết tới hợp đồng.
     */
    @Transactional
    @PreAuthorize("hasRole('ADMIN') or hasAuthority('SALES_WRITE')")
    public OrderResponse thayDong(Long orderId, CreateOrderRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (req.getCustomerId() == null) {
            throw new FieldValidationException("customerId", "Chọn khách hàng.");
        }

        /* Xoá trước khi nạp: các lệnh xoá hàng loạt dọn persistence context, nên thực thể nạp
           trước đó sẽ tách khỏi phiên. Thứ tự theo khoá ngoại. */
        orderItemParticipantRepository.deleteByTenantIdAndOrderId(tenantId, orderId);
        contractDiscountRepository.deleteByTenantIdAndOrderId(tenantId, orderId);
        orderItemRepository.deleteByTenantIdAndOrderId(tenantId, orderId);

        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> new vn.vfl.crm.exception.ResourceNotFoundException("Order", orderId));
        Tenant tenant = order.getTenant();

        Branch branch = new Branch();
        branch.setId(req.getBranchId());
        Customer customer = new Customer();
        customer.setId(req.getCustomerId());
        order.setBranch(branch);
        order.setCustomer(customer);
        /* Không gửi leadId = giữ liên kết cũ. Form sửa báo giá không mang leadId, nên bản trước
           (đặt null) làm mọi hợp đồng lập từ Lead mất lead ngay lần sửa đầu tiên — mốc Won khi
           xác nhận thanh toán không còn lead nào để gắn. */
        if (req.getLeadId() != null) {
            order.setLead(leadChoDon(tenantId, req.getLeadId(), req.getCustomerId(), req.getBranchId()));
        }
        order.setChannel(kenhHopLe(req.getChannel()));
        order.setNotes(req.getNotes());
        order = orderRepository.save(order);

        List<OrderItem> items = ghiDong(order, req, tenant, branch);

        auditService.log("Order", order.getId(), "UPDATE", null, req, req.getBranchId());
        return toResponse(order, items);
    }

    /**
     * Ghi dòng hàng, người tham gia và nguồn giảm cho một đơn đã lưu — phần chung của tạo và
     * sửa.
     */
    private List<OrderItem> ghiDong(Order order, CreateOrderRequest req, Tenant tenant, Branch branch) {
        Long tenantId = tenant.getId();

        /* Khoản giảm CẤP HỢP ĐỒNG được tính trước, bằng CÙNG bộ tính mà preview dùng.
           Kết quả cho ra phần phân bổ xuống từng dòng, cộng vào discount_amount của dòng đó.
           Tính lại ở đây chứ không tin số FE gửi: preview chỉ là thứ người dùng đã NHÌN thấy,
           không phải thứ được ghi. */
        KhoanGiamHopDong giamHopDong = tinhGiamCapHopDong(req, tenant, branch);

        // Create order items with price snapshot
        List<OrderItem> items = new ArrayList<>();
        // Đọc một lần cho cả đơn: mức độ không được đổi giữa hai dòng của cùng một lệnh ghi.
        boolean dangChanSanPham = productReadiness.dangChan(tenantId);
        int lineNo = 0;
        for (OrderItemRequest itemReq : req.getItems()) {
            lineNo++;
            ProductVersion pv = phienBanBanDuoc(tenant.getId(), itemReq.getProductVersionId(), lineNo - 1);
            kiemSanPhamDuDieuKien(tenantId, pv, req.getBranchId(), dangChanSanPham, lineNo - 1);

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

            kiemNgayHen(tenantId, itemReq.getRequestedStartAt(), lineNo - 1);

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
                    /* Ngày hẹn được CHỤP xuống dòng đơn, để lúc kích hoạt (có thể nhiều ngày
                       sau) còn đọc được thứ đã hẹn với khách. */
                    .requestedStartAt(itemReq.getRequestedStartAt())
                    .build();

            item = orderItemRepository.save(item);
            luuNguoiThamGia(tenant, item, itemReq, pv, lineNo - 1, qty);
            items.add(item);
        }

        /* Ghi nguồn giảm SAU khi các dòng đã có: unique index (tenant, order) là chỗ luật
           "một nguồn giảm mỗi hợp đồng" được thi hành, và bản ghi này là thứ chứng từ đọc lại
           chứ không tính ngược từ tiền. */
        giamHopDong.luu(order, TenantContext.getCurrentUserId(), contractDiscountService);
        return items;
    }

    private void luuNguoiThamGia(Tenant tenant, OrderItem item, OrderItemRequest req,
                                 ProductVersion pv, int lineIndex, int quantity) {
        List<OrderItemParticipantRequest> participants = req.getParticipants();
        if (participants == null || participants.isEmpty()) return;

        int max = pv.getMaxParticipants() == null ? 1 : pv.getMaxParticipants();
        if (max <= 1 && participants.size() > 1) {
            throw new FieldValidationException("items[" + lineIndex + "].participants",
                    "Sản phẩm này không phải gói nhiều người");
        }
        if (participants.size() > max) {
            throw new FieldValidationException("items[" + lineIndex + "].participants",
                    "Gói chỉ cho phép tối đa " + max + " người");
        }
        if (quantity != 1) {
            throw new FieldValidationException("items[" + lineIndex + "].quantity",
                    "Dòng có danh sách người tham gia phải có số lượng bằng 1");
        }

        Set<Long> seen = new HashSet<>();
        int seat = 0;
        for (OrderItemParticipantRequest participant : participants) {
            seat++;
            int participantIndex = seat - 1;
            Long customerId = participant.getCustomerId();
            if (customerId == null) {
                // Người mới đã được tạo hồ sơ ở HopDongCommandService trước khi tới đây.
                throw new FieldValidationException(
                        "items[" + lineIndex + "].participants[" + participantIndex + "].customerId",
                        "Chọn khách có sẵn hoặc nhập thông tin người mới cho chỗ này");
            }
            if (!seen.add(customerId)) {
                throw new FieldValidationException("items[" + lineIndex + "].participants",
                        "Một khách hàng không thể chiếm hai chỗ trong cùng gói");
            }
            Customer customer = customerRepository.findByTenantIdAndId(tenant.getId(), customerId)
                    .filter(c -> c.getArchivedAt() == null)
                    .orElseThrow(() -> new FieldValidationException(
                            "items[" + lineIndex + "].participants[" + participantIndex + "].customerId",
                            "Khách hàng không tồn tại hoặc đã lưu trữ"));
            orderItemParticipantRepository.save(OrderItemParticipant.builder()
                    .tenant(tenant)
                    .orderItem(item)
                    .customer(customer)
                    .seatNo(seat)
                    .relationshipLabel(participant.getRelationshipLabel())
                    .build());
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Khoản giảm cấp hợp đồng
    // ═══════════════════════════════════════════════════════════════

    /** {@code ck_orders_1 CHECK (channel IN ('contract','pos'))}. */
    /**
     * Lead mà đơn này chốt. Gắn bừa id như bản trước thì một hợp đồng có thể trỏ vào lead của
     * KHÁCH KHÁC, hoặc vào lead đã đóng — rồi lúc xác nhận thanh toán, markWon ghi đè kết quả
     * của lead đó.
     *
     * <p>Lead chưa gắn CLB (tdq0109 cho phép) nhận CLB bán ở đây: lead Won bắt buộc có CLB
     * (ck_leads_won_has_branch), và CLB bán chính là nơi lead được chốt.
     */
    private Lead leadChoDon(Long tenantId, Long leadId, Long customerId, Long branchId) {
        Lead lead = leadRepository.findByTenantIdAndId(tenantId, leadId)
                .orElseThrow(() -> new FieldValidationException("leadId", "Không tìm thấy lead."));
        if (lead.getCustomer() == null || !lead.getCustomer().getId().equals(customerId)) {
            throw new FieldValidationException("leadId", "Lead không thuộc khách của hợp đồng này.");
        }
        if ("won".equals(lead.getStage()) || "lost".equals(lead.getStage())) {
            throw new vn.vfl.crm.exception.StateConflictException("LEAD_CLOSED",
                    "Lead đã đóng, không lập hợp đồng cho lead này được nữa.");
        }
        if (lead.getBranch() == null && branchId != null) {
            Branch b = new Branch();
            b.setId(branchId);
            lead.setBranch(b);
        }
        return lead;
    }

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

        /**
         * Ghi bản ghi khoản giảm CẤP HỢP ĐỒNG — chỉ khi thật sự có một khoản như vậy.
         *
         * <p>Từ 23/09 bộ tính chạy cho MỌI đơn (để trần 30% bắt được cả giảm ở từng dòng), nên
         * {@code breakdown} không còn là {@code null} khi không có khoản giảm nào. Điều kiện
         * vì thế chuyển sang hỏi đúng câu cần hỏi: có khoản giảm cấp hợp đồng không?
         *
         * <p>Giảm ở từng dòng đã nằm trong {@code order_items.discount_rate} /
         * {@code discount_amount}; dựng thêm một dòng {@code contract_discounts} bằng 0 cho nó
         * là ghi cùng một sự việc ở hai nơi, và hai nơi đó sẽ lệch nhau.
         */
        void luu(Order order, Long actorUserId,
                 vn.vfl.crm.service.sales.contract.ContractDiscountService service) {
            if (breakdown == null) return;
            if (breakdown.sourceDiscount() == null
                    || breakdown.sourceDiscount().signum() == 0) {
                return;
            }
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
     * {@code CONTRACT_DISCOUNT_MANUAL} được kiểm ở đây chứ không
     * chỉ ở màn: ẩn ô nhập trên giao diện không ngăn được một request gửi thẳng.
     */
    /**
     * Phiên bản giá bán được: thuộc đúng đơn vị, và đang trong thời gian hiệu lực.
     *
     * <h3>Hai lỗ được bịt cùng chỗ</h3>
     *
     * <p><strong>Tenant.</strong> Vòng lặp ghi dòng hàng trước đây gọi {@code findById} trần,
     * không lọc tenant — bán được phiên bản giá của đơn vị khác. RLS không đỡ hộ trên
     * production vì ứng dụng ở đó kết nối bằng role superuser, và superuser bỏ qua mọi policy.
     *
     * <p><strong>Hiệu lực.</strong> Kiểm thử 23/09: sản phẩm đã hết hạn vẫn hiện trong form,
     * preview 200, và tạo được HD-00007. Không chỗ nào kiểm {@code valid_from} /
     * {@code valid_to}.
     *
     * <p>{@code valid_to} là mốc LOẠI TRỪ — cùng cách hiểu với
     * {@code ProductVersionService}, nơi suy ra {@code status = active} khi
     * {@code validTo == null || validTo.isAfter(now)}. Hai chỗ đọc cùng một cột thì phải hiểu
     * giống nhau, nếu không màn sẽ báo "còn hiệu lực" cho thứ mà lệnh ghi từ chối.
     *
     * <p>Lỗi trả về là {@code FieldValidationException} chứ không phải
     * {@code IllegalArgumentException}: nó chỉ đúng dòng hàng nào sai, và ra 422 thay vì 500.
     */
    private ProductVersion phienBanBanDuoc(Long tenantId, Long versionId, int chiSoDong) {
        String truong = "items[" + chiSoDong + "].productVersionId";
        ProductVersion pv = productVersionRepository.findById(versionId)
                .filter(v -> v.getTenant().getId().equals(tenantId))
                .orElseThrow(() -> new FieldValidationException(truong,
                        "Phiên bản giá " + versionId + " không tồn tại trong đơn vị này."));

        OffsetDateTime bayGio = OffsetDateTime.now();
        if (pv.getValidFrom() != null && bayGio.isBefore(pv.getValidFrom())) {
            throw new FieldValidationException(truong,
                    "Phiên bản giá này chưa tới ngày hiệu lực (" + pv.getValidFrom() + ").");
        }
        if (pv.getValidTo() != null && !bayGio.isBefore(pv.getValidTo())) {
            throw new FieldValidationException(truong,
                    "Phiên bản giá này đã hết hiệu lực từ " + pv.getValidTo()
                            + ". Chọn phiên bản đang áp dụng.");
        }
        return pv;
    }

    /**
     * Sản phẩm đã đủ điều kiện bán chưa — cùng bộ kiểm mà preview dùng.
     *
     * <h2>Vì sao lệnh ghi phải kiểm lại</h2>
     *
     * Preview là thứ người dùng đã NHÌN thấy, không phải thứ được ghi: không có gì buộc client
     * phải gọi preview trước, và giữa hai lần gọi thì danh mục có thể đã đổi. Cùng lý do mà
     * bảng tiền được tính lại ở đây chứ không nhận từ FE.
     *
     * <h2>Chạy thử thì GHI LOG, không im lặng</h2>
     *
     * Lệnh ghi không có chỗ trả ghi chú như preview. Bỏ qua lặng lẽ sẽ khiến chế độ chạy thử
     * không để lại dấu vết nào ngoài màn báo giá — mà màn ấy thì không ai lưu. Ghi ở mức
     * {@code warn} để danh sách sản phẩm sẽ bị chặn đọc được từ log của chính các đơn đã bán,
     * chứ không chỉ từ báo cáo chạy tay.
     */
    private void kiemSanPhamDuDieuKien(Long tenantId, ProductVersion pv, Long branchId,
                                       boolean dangChan, int chiSoDong) {
        var viPham = productReadiness.kiem(tenantId, pv, branchId, OffsetDateTime.now());
        if (viPham.isEmpty()) return;

        if (!dangChan) {
            for (var vp : viPham) {
                log.warn("Bán sản phẩm chưa đủ điều kiện (chạy thử): tenant={} productVersion={} "
                                + "branch={} {}",
                        tenantId, pv.getId(), branchId,
                        vn.vfl.crm.service.catalog.ProductReadinessService.motDong(vp));
            }
            return;
        }

        /* Báo HẾT vi phạm của dòng trong một lần, không dừng ở cái đầu tiên: người sửa danh mục
           cần biết trọn danh sách để sửa một lượt, thay vì bán lại rồi vấp cái tiếp theo. */
        var errors = new vn.vfl.crm.exception.ProblemException.Errors();
        String truong = "items[" + chiSoDong + "].productVersionId";
        for (var vp : viPham) {
            errors.add(truong, vp.chiTiet());
        }
        errors.throwIfAny("Sản phẩm chưa đủ điều kiện bán.");
    }

    /**
     * Hẹn ngày bắt đầu Ở TƯƠNG LAI chỉ hợp lệ khi chính sách kích hoạt P02 nhận ngày hẹn
     * ({@code startDateRule = REQUESTED_DATE}).
     *
     * <p>Kiểm ở lúc BÁN, không đợi lúc kích hoạt: tới lúc đó tiền đã thu, và gói chỉ còn cách
     * dừng ở {@code pending} với một vướng mắc mà người bán không gây ra được nữa. Ngày hôm nay
     * hoặc đã qua luôn nhận — kích hoạt ngay là đúng lời hẹn. Chính sách chưa cấu hình thì để
     * bước kích hoạt báo {@code POLICY_NOT_CONFIGURED}, không chặn việc bán ở đây.
     */
    private void kiemNgayHen(Long tenantId, OffsetDateTime ngayHen, int lineIndex) {
        if (ngayHen == null || !ngayHen.isAfter(OffsetDateTime.now())) return;
        activationPolicyProvider.forTenant(tenantId)
                .filter(p -> p.startDateRule()
                        != vn.vfl.crm.service.membership.eligibility.ActivationPolicy.StartDateRule.REQUESTED_DATE)
                .ifPresent(p -> {
                    throw new FieldValidationException("items[" + lineIndex + "].requestedStartAt",
                            "Chính sách kích hoạt hiện tính hiệu lực từ lúc kích hoạt, không hẹn được ngày "
                                    + "bắt đầu trong tương lai. Để trống ngày bắt đầu (hoặc chọn hôm nay), "
                                    + "hoặc đổi chính sách sang startDateRule = REQUESTED_DATE.");
                });
    }

    private KhoanGiamHopDong tinhGiamCapHopDong(CreateOrderRequest req, Tenant tenant, Branch branch) {
        var source = nguonGiam(req.getDiscountSource());

        /* ════════════════════════════════════════════════════════════════════
           LUÔN chạy bộ tính, kể cả khi nguồn giảm là `none`
           ════════════════════════════════════════════════════════════════════

           Bản cũ return sớm ở đây khi `source == NONE` và không có chương trình lẫn số nhập
           tay. Nó bỏ qua MỘT nguồn giảm thứ ba đang nằm ngay trong yêu cầu: giảm ở TỪNG DÒNG
           (`items[].discountRate` / `items[].discountAmount`), thứ được ghi thẳng xuống
           `order_items` ở vòng lặp phía trên.

           Hệ quả đo được (báo cáo kiểm thử 23/09) — cả ba đều tạo hợp đồng thành công:

             · giảm dòng 50%
             · giảm dòng tuyệt đối 40%
             · giảm tay 20% + giảm dòng 20% = 40%

           Trần 30% vì thế chưa từng có hiệu lực trên đường này. Ràng buộc DB
           `ck_contract_discounts_cap` không đỡ được, vì nó canh bảng `contract_discounts` —
           tức khoản giảm CẤP HỢP ĐỒNG — còn giảm dòng sống ở `order_items`.

           Cùng một nhánh return sớm cũng bỏ qua việc đối chiếu `quoteDigest`, nên một digest
           bịa vẫn lưu được hợp đồng.

           Nay không return sớm nữa: bộ tính chạy cho mọi đơn. Khi thật sự không có khoản giảm
           nào thì nó cho ra breakdown với discount = 0 — không tốn gì, và `ContractDiscountService`
           đã không ghi dòng `contract_discounts` rỗng. */

        var principal = TenantContext.getCurrentPrincipal();
        Long tenantId = tenant.getId();
        Long branchId = branch.getId();

        List<vn.vfl.crm.service.sales.pricing.ContractPricing.Line> lines = new ArrayList<>();
        for (OrderItemRequest itemReq : req.getItems()) {
            ProductVersion pv = phienBanBanDuoc(tenantId, itemReq.getProductVersionId(), lines.size());
            int qty = itemReq.getQuantity() != null ? itemReq.getQuantity() : 1;
            BigDecimal niemYet = pv.getListPriceGross() == null ? BigDecimal.ZERO : pv.getListPriceGross();

            /* Đơn giá THỰC sau khoản giảm của chính dòng — không phải giá niêm yết.

               Bản cũ truyền `niemYet` vào cả hai vị trí, nên bộ tính luôn thấy
               `lineDiscount = qty × (list − unit) = 0`: giảm dòng vô hình với trần 30%. Đó là
               lý do "giảm tay 20% + giảm dòng 20%" lọt qua — bộ tính chỉ nhìn thấy 20%.

               Công thức khớp ĐÚNG số học của vòng lặp ghi `order_items` phía trên (và của
               `ck_order_items_7`): gross = round(qty × đơn giá × (1 − rate)) − amount. Chia
               ngược cho qty để ra đơn giá thực. */
            BigDecimal rate = itemReq.getDiscountRate() != null
                    ? itemReq.getDiscountRate() : BigDecimal.ZERO;
            BigDecimal amount = itemReq.getDiscountAmount() != null
                    ? itemReq.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal lineGross = niemYet
                    .multiply(BigDecimal.valueOf(qty))
                    .multiply(BigDecimal.ONE.subtract(rate))
                    .setScale(2, RoundingMode.HALF_UP)
                    .subtract(amount);
            BigDecimal donGiaThuc = qty <= 0 ? niemYet
                    : lineGross.divide(BigDecimal.valueOf(qty), 2, RoundingMode.HALF_UP);

            lines.add(new vn.vfl.crm.service.sales.pricing.ContractPricing.Line(
                    pv.getProduct().getId(), pv.getId(), qty,
                    /* Không còn giá sàn (một mức giá từ 26/09/2026). */
                    niemYet, donGiaThuc, null,
                    pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate()));
        }

        var contractType = vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType
                .from(req.getContractType());
        var program = source == vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.PROGRAM
                ? promotionEligibility.doc(tenantId, req.getPromotionId(), branchId,
                        contractType,
                        OffsetDateTime.now())
                : null;

        var pricingReq = new vn.vfl.crm.service.sales.pricing.ContractPricing.Request(
                branchId,
                contractType,
                lines,
                source,
                req.getPromotionId() == null ? null : Long.valueOf(req.getPromotionId().trim()),
                req.getManualAmount() == null || req.getManualAmount().isBlank()
                        ? null : new BigDecimal(req.getManualAmount().trim()).setScale(2, RoundingMode.HALF_UP),
                req.getManualReason(),
                permissionEvaluator.hasPermission(principal, "CONTRACT_DISCOUNT_MANUAL", branchId),
                false);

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
