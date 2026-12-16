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
import java.util.Map;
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
    private final vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;
    /** PAY-10 / ORD-03 (đợt C): huỷ đơn chưa thu thì trả lượt voucher; voucher đã tiêu tính trần 30%. */
    private final vn.vfl.crm.service.catalog.voucher.TraLuotVoucherService traLuotVoucher;
    /** ORD-01 (đợt C): xác nhận đơn qua endpoint cũ cũng phải qua chặn duyệt giảm tay. */
    private final vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /**
     * Ai được lập / sửa đơn hợp đồng.
     *
     * <p>Trước đợt C chỉ {@code SALES_WRITE}. Bộ quyền SRS (V30 + srs_vai_tro_quyen.sql) cấp cho Sale
     * {@code CONTRACT_CREATE} / {@code ORDER_CREATE} chứ không cấp {@code SALES_WRITE} — Sale lập hợp
     * đồng bị 403 ngay ở đây. Nhận cả ba mã: tập người qua được hôm qua vẫn qua, cộng đúng những
     * người SRS 8.2 cho lập đơn.
     */
    static final String QUYEN_LAP = "hasRole('ADMIN') or hasAnyAuthority('SALES_WRITE','ORDER_CREATE','CONTRACT_CREATE')";

    @Transactional
    @PreAuthorize(QUYEN_LAP)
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
        kiemTraNguoiTraTien(tenantId, req);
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

        // Đơn vừa tạo chưa thể có lượt voucher nào — không cần đọc sổ voucher.
        List<OrderItem> items = ghiDong(order, req, tenant, branch, BigDecimal.ZERO);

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
    @PreAuthorize(QUYEN_LAP)
    public OrderResponse thayDong(Long orderId, CreateOrderRequest req) {
        Long tenantId = TenantContext.getCurrentTenantId();
        if (req.getCustomerId() == null) {
            throw new FieldValidationException("customerId", "Chọn khách hàng.");
        }
        kiemTraNguoiTraTien(tenantId, req);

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

        /* PAY-10: voucher đã tiêu cho đơn (lượt chưa đảo) không trừ vào giá hợp đồng (G11) nhưng
           chiếm trần 30% — đọc lại mỗi lần sửa báo giá. */
        List<OrderItem> items = ghiDong(order, req, tenant, branch,
                traLuotVoucher.giamDaTieu(tenantId, orderId));

        auditService.log("Order", order.getId(), "UPDATE", null, req, req.getBranchId());
        return toResponse(order, items);
    }

    /**
     * Ghi dòng hàng, người tham gia và nguồn giảm cho một đơn đã lưu — phần chung của tạo và
     * sửa.
     */
    private List<OrderItem> ghiDong(Order order, CreateOrderRequest req, Tenant tenant, Branch branch,
                                    BigDecimal voucherDaTieu) {
        Long tenantId = tenant.getId();

        /* Khoản giảm CẤP HỢP ĐỒNG được tính trước, bằng CÙNG bộ tính mà preview dùng.
           Kết quả cho ra phần phân bổ xuống từng dòng, cộng vào discount_amount của dòng đó.
           Tính lại ở đây chứ không tin số FE gửi: preview chỉ là thứ người dùng đã NHÌN thấy,
           không phải thứ được ghi. */
        KhoanGiamHopDong giamHopDong = tinhGiamCapHopDong(req, tenant, branch, voucherDaTieu);

        // Create order items with price snapshot
        List<OrderItem> items = new ArrayList<>();
        // Đọc một lần cho cả đơn: mức độ không được đổi giữa hai dòng của cùng một lệnh ghi.
        boolean dangChanSanPham = productReadiness.dangChan(tenantId);
        /* V48: vật phẩm tặng kèm của chương trình ghi MỘT lần cho cả hợp đồng — vào dòng đầu tiên
           trong phạm vi — không nhân theo số dòng. */
        /* Vật phẩm tặng: một lần cho cả hợp đồng MỖI chương trình (31/10 — nhiều KM). */
        Set<Long> daGhiVatPham = new java.util.HashSet<>();
        int lineNo = 0;
        for (OrderItemRequest itemReq : req.getItems()) {
            lineNo++;
            ProductVersion pv = phienBanBanDuoc(tenant.getId(), itemReq.getProductVersionId(), lineNo - 1);
            /* BR-51 / ORD-06 (V36): phí dịch vụ đi đơn phí riêng, vé trải nghiệm cấp từ Lead —
               cả hai không nằm trong hợp đồng và không sinh gói. */
            String loaiSp = pv.getProduct().getProductType();
            if ("service_fee".equals(loaiSp) || "trial_pass".equals(loaiSp)) {
                throw new FieldValidationException("items[" + (lineNo - 1) + "].productVersionId",
                        "service_fee".equals(loaiSp)
                                ? "Phí dịch vụ lập bằng đơn phí dịch vụ, không đưa vào hợp đồng."
                                : "Vé trải nghiệm cấp từ Lead, không đưa vào hợp đồng.");
            }
            kiemSanPhamDuDieuKien(tenantId, pv, req.getBranchId(), dangChanSanPham, lineNo - 1);

            int qty = itemReq.getQuantity() != null ? itemReq.getQuantity() : 1;
            BigDecimal unitPrice = pv.getListPriceGross();
            BigDecimal discRate = itemReq.getDiscountRate() != null ? itemReq.getDiscountRate() : BigDecimal.ZERO;
            BigDecimal discAmt = itemReq.getDiscountAmount() != null ? itemReq.getDiscountAmount() : BigDecimal.ZERO;
            // Phần khoản giảm cấp hợp đồng rơi vào dòng này.
            discAmt = discAmt.add(giamHopDong.phanBoCuaDong(lineNo));
            BigDecimal taxRate = pv.getTaxRate();

            /* Tiền dòng theo QĐ1 (V39): đơn giá và khoản giảm là tiền CHƯA VAT, thuế cộng thêm.

                 ck_order_items_7  net   = round(qty × unit_price_gross × (1 − discount_rate), 2)
                                           − discount_amount        (dòng price_includes_tax = false)
                 ck_order_items_6  gross = net + tax

               discount_amount chỉ giữ khoản giảm TUYỆT ĐỐI; phần trăm nằm ở discount_rate — gộp cả hai
               vào discount_amount là trừ hai lần dưới ck_7. Phép tính nằm ở ThueVat, dùng chung với bộ
               tính giá hợp đồng, để số trên dòng đơn khớp đúng bảng giá đã xem trước. */
            vn.vfl.crm.service.sales.pricing.ThueVat.Dong tien =
                    vn.vfl.crm.service.sales.pricing.ThueVat.dongDon(unitPrice, qty, discRate, discAmt, taxRate);
            if (tien == null) {
                // ck_order_items_5 forbids a negative line; refuse rather than write one.
                throw new FieldValidationException("items[" + (lineNo - 1) + "].discountAmount",
                        "Giảm giá vượt quá giá trị dòng hàng");
            }

            String duyetNgay = kiemNgayHen(tenantId, itemReq.getRequestedStartAt(), lineNo - 1);

            /* V48 — quà của chương trình khuyến mãi, CHỤP xuống dòng đơn: sửa chương trình về sau
               không đổi hợp đồng đã lập. Cộng thêm vào phần tặng nhập tay của dòng (nếu có). */
            QuaDong qua = QuaDong.KHONG;
            for (var km : giamHopDong.programs()) {
                QuaDong q = quaChoDong(km, pv, !daGhiVatPham.contains(km.id()));
                if (q.vatPham() != null) daGhiVatPham.add(km.id());
                qua = qua.cong(q);
            }
            kiemTangTay(itemReq, pv, lineNo - 1);
            kiemGiaHan(req, pv, lineNo - 1);
            int tangThang = (itemReq.getBonusMonths() != null ? itemReq.getBonusMonths() : 0) + qua.thang();
            int tangNgay = (itemReq.getBonusDays() != null ? itemReq.getBonusDays() : 0) + qua.ngay();
            int tangBuoi = (itemReq.getBonusSessions() != null ? itemReq.getBonusSessions() : 0) + qua.buoi();
            String moTaQua = noiMoTa(itemReq.getGiftDescription(), qua.vatPham());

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
                    .grossAmount(tien.gross())
                    .taxAmount(tien.tax())
                    .netAmount(tien.net())
                    .priceIncludesTax(false)
                    .isGift(itemReq.getIsGift() != null ? itemReq.getIsGift() : false)
                    .giftDescription(moTaQua)
                    .bonusSessions(tangBuoi)
                    .bonusDays(tangNgay)
                    .bonusMonths(tangThang)
                    .manualBonusMonths(itemReq.getBonusMonths() != null ? itemReq.getBonusMonths() : 0)
                    .manualBonusDays(itemReq.getBonusDays() != null ? itemReq.getBonusDays() : 0)
                    .manualBonusSessions(itemReq.getBonusSessions() != null ? itemReq.getBonusSessions() : 0)
                    /* Ngày hẹn được CHỤP xuống dòng đơn, để lúc kích hoạt (có thể nhiều ngày
                       sau) còn đọc được thứ đã hẹn với khách. */
                    .requestedStartAt(itemReq.getRequestedStartAt())
                    .startApprovalStatus(duyetNgay)
                    .build();

            item = orderItemRepository.save(item);
            luuNguoiThamGia(tenant, item, itemReq, pv, lineNo - 1, qty);
            items.add(item);
        }

        /* Ghi nguồn giảm SAU khi các dòng đã có: mỗi nguồn (program / manual) một dòng — unique
           (tenant, order, source) của V35 — và bản ghi này là thứ chứng từ đọc lại chứ không tính
           ngược từ tiền. */
        giamHopDong.luu(order, TenantContext.getCurrentUserId(), contractDiscountService);
        return items;
    }

    /** Quà của chương trình rơi vào một dòng đơn. */
    record QuaDong(int thang, int ngay, int buoi, String vatPham) {
        static final QuaDong KHONG = new QuaDong(0, 0, 0, null);

        /** Quà của nhiều chương trình trên cùng dòng CỘNG lại (31/10). */
        QuaDong cong(QuaDong khac) {
            return new QuaDong(thang + khac.thang, ngay + khac.ngay, buoi + khac.buoi, noiMoTa(vatPham, khac.vatPham));
        }
    }

    /**
     * Bug log #12 — gifts typed by hand on a line: sessions only on a PT package, months / days only on a
     * package with a validity (membership / PT / class). Anything else would be stored and never used.
     */
    private static void kiemTangTay(OrderItemRequest req, ProductVersion pv, int index) {
        String loai = pv.getProduct() == null ? null : pv.getProduct().getProductType();
        if (req.getBonusSessions() != null && req.getBonusSessions() > 0 && !"pt_package".equals(loai)) {
            throw new FieldValidationException("items[" + index + "].bonusSessions", "Chỉ gói PT mới tặng buổi.");
        }
        boolean coHan = loai != null && LOAI_NHAN_THANG.contains(loai);
        if (req.getBonusMonths() != null && req.getBonusMonths() > 0 && !coHan) {
            throw new FieldValidationException("items[" + index + "].bonusMonths", "Sản phẩm này không có hạn dùng để tặng tháng.");
        }
        if (req.getBonusDays() != null && req.getBonusDays() > 0 && !coHan) {
            throw new FieldValidationException("items[" + index + "].bonusDays", "Sản phẩm này không có hạn dùng để tặng ngày.");
        }
    }

    /** Bug log #39: an "extension" contract may only sell PT packages. */
    private static void kiemGiaHan(CreateOrderRequest req, ProductVersion pv, int index) {
        if (vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType.from(req.getContractType())
                != vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType.EXTENSION) return;
        String loai = pv.getProduct() == null ? null : pv.getProduct().getProductType();
        if (!vn.vfl.crm.service.membership.GiaHanLuat.LOAI_DUOC_GIA_HAN.equals(loai)) {
            throw new FieldValidationException("items[" + index + "].productVersionId",
                    "Hợp đồng gia hạn chỉ dùng cho gói PT.");
        }
    }

    /** Loại sản phẩm nhận tháng tặng: gói có hạn dùng tính theo tháng. */
    private static final Set<String> LOAI_NHAN_THANG = Set.of("membership", "pt_package", "class_pack");

    /**
     * Quà của chương trình cho một dòng (V48).
     *
     * <ul>
     *   <li>Tháng / ngày (V80): mọi gói hội viên / PT / lớp trong phạm vi — cộng vào {@code bonus_months} /
     *       {@code bonus_days}, đường kích
     *       hoạt cộng nó vào hạn dùng.</li>
     *   <li>Buổi: chỉ gói PT — {@code MembershipGrantService} ghi {@code bonus_sessions} thành một dòng
     *       'bonus' riêng của sổ buổi PT; gói khác không có sổ buổi để cộng.</li>
     *   <li>Vật phẩm: một lần cho cả hợp đồng, ở dòng đầu tiên trong phạm vi.</li>
     * </ul>
     */
    static QuaDong quaChoDong(vn.vfl.crm.service.sales.pricing.ContractPricing.Program program,
                              ProductVersion pv, boolean conVatPham) {
        if (program == null || !program.coQuaTang() || pv == null || pv.getProduct() == null) return QuaDong.KHONG;
        if (!program.apCho(pv.getProduct().getId())) return QuaDong.KHONG;
        String loai = pv.getProduct().getProductType();
        int thang = LOAI_NHAN_THANG.contains(loai) ? program.giftMonths() : 0;
        int ngay = LOAI_NHAN_THANG.contains(loai) ? program.giftDays() : 0;
        int buoi = "pt_package".equals(loai) ? program.giftSessions() : 0;
        String vatPham = conVatPham && program.giftItem() != null && !program.giftItem().isBlank()
                ? "Tặng kèm (" + program.code() + "): " + program.giftItem().trim()
                : null;
        return new QuaDong(thang, ngay, buoi, vatPham);
    }

    private static String noiMoTa(String cua, String them) {
        if (them == null) return cua;
        if (cua == null || cua.isBlank()) return them;
        return cua.trim() + "; " + them;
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
            /* SYS-08: người dùng gói dưới 18 tuổi phải có người giám hộ (hợp đồng). */
            if (item.getOrder() != null && "contract".equals(item.getOrder().getChannel())) {
                hoSoKhach.kiemTraNguoiDung(customer,
                        "items[" + lineIndex + "].participants[" + participantIndex + "].customerId");
            }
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

    /**
     * SYS-08 / SYS-11: người trả tiền của hợp đồng phải là hồ sơ đang dùng và đủ 18 tuổi
     * (GUARDIAN_REQUIRED). Bán lẻ ở quầy (pos) chỉ chặn hồ sơ đã ngừng dùng.
     */
    private void kiemTraNguoiTraTien(Long tenantId, CreateOrderRequest req) {
        if ("contract".equals(kenhHopLe(req.getChannel()))) {
            hoSoKhach.kiemTraNguoiTraTien(tenantId, req.getCustomerId(), "customerId");
        } else {
            customerRepository.findByTenantIdAndId(tenantId, req.getCustomerId())
                    .filter(c -> c.getArchivedAt() != null)
                    .ifPresent(c -> {
                        throw new vn.vfl.crm.exception.ProblemException(409, "Hồ sơ khách đã ngừng dùng.",
                                null, vn.vfl.crm.service.customer.HoSoKhachService.MA_NGUNG_DUNG);
                    });
        }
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
            vn.vfl.crm.service.sales.pricing.ContractPricing.KetQuaCongDon ketQua,
            /* Thực thể chương trình theo id — để ghi FK của từng dòng `program`. */
            Map<Long, vn.vfl.crm.entity.product.Promotion> promotions,
            /* V48 / 31/10: các chương trình đã đọc (kèm quà tặng), theo thứ tự chọn; rỗng khi không dùng. */
            List<vn.vfl.crm.service.sales.pricing.ContractPricing.Program> programs) {

        static KhoanGiamHopDong khong() {
            return new KhoanGiamHopDong(null, Map.of(), List.of());
        }

        private vn.vfl.crm.service.sales.pricing.ContractPricing.Program program(Long id) {
            return id == null ? null
                    : programs.stream().filter(p -> id.equals(p.id())).findFirst().orElse(null);
        }

        BigDecimal phanBoCuaDong(int lineNo) {
            if (ketQua == null) return BigDecimal.ZERO;
            var breakdown = ketQua.tong();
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
            if (ketQua == null) return;
            /* Một nguồn: đúng một bản ghi như trước đợt C. KM + giảm tay: hai bản ghi, mỗi nguồn
               một (KetQuaCongDon.theoNguon) — nguồn nào ra 0 đồng thì không ghi dòng rỗng. */
            for (var breakdown : ketQua.theoNguon()) {
                boolean laKm = breakdown.source()
                        == vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.PROGRAM;
                /* V48: chương trình chỉ tặng kèm giảm 0 đồng nhưng VẪN ghi dòng `program` — đó là chỗ
                   hợp đồng nhớ đã dùng chương trình nào (màn sửa báo giá đọc lại khuyenMaiId từ đây;
                   thiếu nó thì lần sửa sau rơi mất chương trình và quà). */
                var km = laKm ? program(breakdown.promotionId()) : null;
                boolean giuDongQua = km != null && km.coQuaTang();
                if ((breakdown.sourceDiscount() == null
                        || breakdown.sourceDiscount().signum() == 0) && !giuDongQua) {
                    continue;
                }
                service.chot(order, breakdown, null,
                        laKm ? promotions.get(breakdown.promotionId()) : null, actorUserId);
            }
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
    private String kiemNgayHen(Long tenantId, OffsetDateTime ngayHen, int lineIndex) {
        if (ngayHen == null || !ngayHen.isAfter(OffsetDateTime.now())) return null;
        var policy = activationPolicyProvider.forTenant(tenantId);
        policy.filter(p -> !p.acceptsRequestedDate())
                .ifPresent(p -> {
                    throw new FieldValidationException("items[" + lineIndex + "].requestedStartAt",
                            "Chính sách kích hoạt hiện tính hiệu lực từ lúc kích hoạt, không hẹn được ngày "
                                    + "bắt đầu trong tương lai. Để trống ngày bắt đầu (hoặc chọn hôm nay), "
                                    + "hoặc đổi chính sách sang startDateRule = REQUESTED_DATE.");
                });
        /* Bug log row 16: further than autoStartDays from today (the contract is signed around
           now) needs a director. Activation re-checks against the real signing date. */
        Integer days = policy.map(p -> p.autoStartDays()).orElse(null);
        return days != null && ngayHen.isAfter(OffsetDateTime.now().plusDays(days))
                ? vn.vfl.crm.service.membership.StartApproval.PENDING : null;
    }

    private KhoanGiamHopDong tinhGiamCapHopDong(CreateOrderRequest req, Tenant tenant, Branch branch,
                                                BigDecimal voucherDaTieu) {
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
        /* Đợt C (PAY-02): chương trình đi kèm được cả nguồn `manual` — đọc nó khi có promotionId
           và nguồn không phải `none` (`none` kèm dữ liệu bị bộ tính từ chối, không được lặng lẽ bỏ). */
        /* 31/10: nhiều chương trình — promotionIds (theo thứ tự chọn), hoặc promotionId lẻ như cũ. */
        List<String> idKm = vn.vfl.crm.service.sales.pricing.PromotionEligibilityService
                .gopId(req.getPromotionId(), req.getPromotionIds());
        boolean coChuongTrinh = !idKm.isEmpty()
                && source != vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource.NONE;
        List<vn.vfl.crm.service.sales.pricing.ContractPricing.Program> programs = coChuongTrinh
                ? promotionEligibility.docNhieu(tenantId, idKm, branchId, contractType, OffsetDateTime.now())
                : List.of();
        List<Long> soIdKm = vn.vfl.crm.service.sales.pricing.PromotionEligibilityService.soId(idKm);

        var pricingReq = new vn.vfl.crm.service.sales.pricing.ContractPricing.Request(
                branchId,
                contractType,
                lines,
                source,
                soIdKm.isEmpty() ? null : soIdKm.get(0),
                req.getManualAmount() == null || req.getManualAmount().isBlank()
                        ? null : new BigDecimal(req.getManualAmount().trim()).setScale(2, RoundingMode.HALF_UP),
                req.getManualReason(),
                /* DISCOUNT_MANUAL (SRS) hoặc mã cũ CONTRACT_DISCOUNT_MANUAL: vai trò giữ mã cũ đã
                   được coi như giữ mã SRS (MaQuyenSrs.moRong), nhưng Sale theo bộ quyền SRS chỉ có
                   mã mới — kiểm riêng mã cũ thì Sale bị 403 khi giảm tay. */
                req.isImportFromSheet()
                        || permissionEvaluator.hasPermission(principal,
                        vn.vfl.crm.security.authorization.MaQuyenSrs.DISCOUNT_MANUAL, branchId)
                        || permissionEvaluator.hasPermission(principal, "CONTRACT_DISCOUNT_MANUAL", branchId),
                false,
                soIdKm);

        /* Contract import (sheet DOANH SỐ): the sold value stands, no company ceiling (see CreateOrderRequest). */
        var limits = req.isImportFromSheet()
                ? new vn.vfl.crm.service.thamso.ThamSoTien.HanMucGiam(new BigDecimal("0.9999"), new BigDecimal("0.9999"))
                : duyetGiamTay.limits(tenantId);
        var ketQua = vn.vfl.crm.service.sales.pricing.ContractPricingCalculator
                .tinhCongDon(pricingReq, programs, voucherDaTieu, limits.tuApToiDa(), limits.tranTong());
        var breakdown = ketQua.tong();

        String digest = req.getQuoteDigest();
        if (digest != null && !digest.isBlank() && !digest.equals(breakdown.fingerprint())) {
            throw new vn.vfl.crm.exception.StateConflictException("QUOTE_CHANGED",
                    "Giá đã thay đổi so với lần xem trước. Xem lại bảng giá rồi lưu.");
        }

        Map<Long, vn.vfl.crm.entity.product.Promotion> promotionEntities = new java.util.HashMap<>();
        for (var p : programs) {
            var e = entityManagerPromotion(tenantId, p.id());
            if (e != null) promotionEntities.put(p.id(), e);
        }
        return new KhoanGiamHopDong(ketQua, promotionEntities, programs);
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
        // ORD-01: đường cũ này cũng không được chốt đơn khi giảm tay vượt hạn mức chưa duyệt.
        duyetGiamTay.kiemTruocChotBan(order);

        order.setStatus("confirmed");
        order.setSoldAt(OffsetDateTime.now());
        order = orderRepository.save(order);

        auditService.log("Order", order.getId(), "CONFIRM", "draft", "confirmed");
        return toResponse(order, orderItemRepository.findByOrderId(orderId));
    }

    /** Endpoint cũ {@code POST /orders/{id}/cancel} không có thân — không mang được lý do. */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public OrderResponse cancelOrder(Long orderId) {
        return cancelOrder(orderId, null);
    }

    /**
     * Huỷ đơn — ORD-03.
     *
     * <ul>
     *   <li>Đơn Nháp: {@code ORDER_CANCEL_DRAFT} tại CLB bán (mã cũ CONTRACT_CREATE / ORDER_CREATE
     *       mở rộng sang mã này qua MaQuyenSrs).</li>
     *   <li>Đơn Đã chốt chưa có khoản thu xác nhận: {@code ORDER_CANCEL_CONFIRMED} + lý do bắt buộc
     *       ({@code REASON_REQUIRED}).</li>
     *   <li>Đơn có phiếu thu đã xác nhận — hoặc đang chờ xác minh (G14) — không huỷ trực tiếp:
     *       409 {@code ORDER_HAS_PAYMENT}; phải đi huỷ gói + hoàn tiền.</li>
     * </ul>
     *
     * Hợp đồng nháp / chờ thu tiền của đơn huỷ theo (ORD-03 "hợp đồng nháp ... bị hủy theo"), lượt
     * voucher được trả (PAY-10). Quyền kiểm bằng PermissionEvaluator tại CLB của đơn, không bằng
     * {@code @PreAuthorize} theo tập quyền gộp mọi CLB.
     */
    @Transactional
    @PreAuthorize("isAuthenticated()")
    public OrderResponse cancelOrder(Long orderId, String lyDo) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> new vn.vfl.crm.exception.ResourceNotFoundException("Order", orderId));
        var principal = TenantContext.getCurrentPrincipal();
        Long branchId = order.getBranch().getId();
        String truoc = order.getStatus();
        String lyDoSach = lyDo == null || lyDo.isBlank() ? null : lyDo.trim();

        if ("cancelled".equals(truoc)) {
            throw new vn.vfl.crm.exception.StateConflictException("INVALID_TRANSITION", "Đơn đã huỷ.");
        }
        if (!"draft".equals(truoc) && !"confirmed".equals(truoc)) {
            throw new vn.vfl.crm.exception.StateConflictException("INVALID_TRANSITION",
                    "Chỉ huỷ được đơn Nháp hoặc Đã chốt (hiện: " + truoc + ").");
        }
        String ma = "draft".equals(truoc)
                ? vn.vfl.crm.security.authorization.MaQuyenSrs.ORDER_CANCEL_DRAFT
                : vn.vfl.crm.security.authorization.MaQuyenSrs.ORDER_CANCEL_CONFIRMED;
        permissionEvaluator.requirePermission(principal, ma, branchId);

        Number phieu = (Number) em.createNativeQuery("""
                        select count(*) from payments
                         where tenant_id = :t and order_id = :o and direction = 'receipt'
                           and status in ('confirmed', 'pending')
                        """)
                .setParameter("t", tenantId).setParameter("o", orderId).getSingleResult();
        if (phieu.longValue() > 0) {
            throw new vn.vfl.crm.exception.ProblemException(409,
                    "Đơn đã có khoản thu (đã xác nhận hoặc chờ xác minh) — không huỷ trực tiếp. "
                            + "Huỷ / làm thất bại phiếu chờ, hoặc đi luồng huỷ gói + hoàn tiền.",
                    null, "ORDER_HAS_PAYMENT");
        }
        if ("confirmed".equals(truoc) && lyDoSach == null) {
            throw new vn.vfl.crm.exception.ProblemException(400, "Huỷ đơn đã chốt phải có lý do.",
                    java.util.Map.of("lyDo", List.of("Nhập lý do huỷ.")), "REASON_REQUIRED");
        }

        order.setStatus("cancelled");
        order = orderRepository.save(order);
        /* Hợp đồng chưa phát hành của đơn huỷ theo — để không còn một "Báo giá"/"Chờ thu tiền" trỏ
           vào đơn đã huỷ. Hợp đồng đã qua phát hành thì đơn không thể còn ở draft/confirmed-chưa-thu. */
        em.createNativeQuery("""
                        update contracts
                           set workflow_status = 'void', status = 'void', cancelled_at = now(),
                               cancellation_reason = coalesce(:ld, 'Huỷ đơn'), updated_at = now()
                         where tenant_id = :t and order_id = :o
                           and workflow_status in ('draft', 'awaiting_payment')
                        """)
                .setParameter("ld", lyDoSach == null ? "Huỷ đơn" : lyDoSach)
                .setParameter("t", tenantId).setParameter("o", orderId).executeUpdate();
        traLuotVoucher.traLuotChoDon(tenantId, orderId, lyDoSach == null ? "Huỷ đơn nháp" : lyDoSach,
                TenantContext.getCurrentUserId());
        auditService.log("Order", order.getId(), "CANCEL", truoc,
                lyDoSach == null ? "cancelled" : java.util.Map.of("status", "cancelled", "lyDo", lyDoSach), branchId);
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
