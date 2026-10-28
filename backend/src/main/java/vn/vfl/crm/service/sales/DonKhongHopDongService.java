package vn.vfl.crm.service.sales;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.vfl.crm.config.TenantContext;
import vn.vfl.crm.entity.customer.Customer;
import vn.vfl.crm.entity.customer.Lead;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.platform.User;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.Payment;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.OrderRepository;
import vn.vfl.crm.repository.PaymentRepository;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.finance.PhanBoThanhToan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Đơn bán KHÔNG qua hợp đồng: đơn phí dịch vụ (ORD-06) và vé trải nghiệm có phí (CRM-08).
 *
 * <h2>Vì sao không đi qua {@link OrderService}</h2>
 *
 * {@code OrderService.ghiDong} là đường của hợp đồng: khoản giảm cấp hợp đồng, người tham gia,
 * ngày hẹn kích hoạt, kiểm sẵn sàng của sản phẩm sinh gói. Không thứ nào áp cho phí dịch vụ hay
 * vé — mà kiểm sẵn sàng còn chặn nhầm vì sản phẩm loại này không có quyền lợi gói. Ở đây chỉ còn
 * phần tiền, và phần tiền dùng CÙNG công thức với {@code ghiDong}: giá niêm yết là giá đã gồm
 * thuế, thuế được TÁCH ra (ck_order_items_6 / _7).
 *
 * <h2>Thu tiền một nút</h2>
 *
 * Giống nút "Xác nhận đã thanh toán" của hợp đồng: phiếu thu được ghi ở trạng thái
 * {@code confirmed} ngay, nên người bấm phải có {@code PAYMENT_CONFIRM} tại CLB của đơn. Khi đơn
 * thu đủ, {@link DonDaThuDu} được phát trong cùng transaction — vé trải nghiệm có phí nghe sự kiện
 * này để chuyển sang Còn hiệu lực.
 */
@Service
@RequiredArgsConstructor
public class DonKhongHopDongService {

    public static final String KIND_SALE = "sale";
    public static final String KIND_SERVICE_FEE = "service_fee";
    private static final String PERM_CONFIRM = "PAYMENT_CONFIRM";
    private static final Set<String> PHUONG_THUC = Set.of("cash", "bank_transfer", "card", "other");

    @PersistenceContext
    private EntityManager em;

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final PhanBoThanhToan phanBoThanhToan;
    private final PermissionEvaluator permissionEvaluator;
    private final AuditService auditService;
    private final ApplicationEventPublisher events;
    /** PAY-15: tiền mặt vào ca thu ngân đang mở của CLB (đợt B). */
    private final vn.vfl.crm.service.pos.GanCaThuNgan ganCa;
    /** PAY-08: khoản thu xác nhận → biên nhận (đợt C nghe sự kiện). Trường, không qua constructor. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private vn.vfl.crm.service.tien.SuKienTien suKienTien;

    /** Một dòng của đơn: phiên bản đang bán, số lượng, và đơn giá ghi đè (null = giá niêm yết). */
    public record Dong(ProductVersion phienBan, int soLuong, BigDecimal donGia) {
        public Dong(ProductVersion phienBan, int soLuong) {
            this(phienBan, soLuong, null);
        }
    }

    /** Đơn đã thu đủ — phát trong transaction của lần thu tiền cuối. */
    public record DonDaThuDu(Long tenantId, Long orderId) {}

    /**
     * Tạo đơn ở trạng thái Đã chốt (ORD-06: "(Tạo mới) → Đã chốt"), kênh {@code pos}.
     * Bên gọi đã kiểm loại sản phẩm và quyền; ở đây chỉ ghi.
     */
    @Transactional
    public Order taoDon(Long branchId, Long customerId, Lead lead, String kind, Long changeRequestId,
                        String ghiChu, List<Dong> dong) {
        return taoDon(branchId, customerId, lead, kind, changeRequestId, null, ghiChu, dong);
    }

    @Transactional
    public Order taoDon(Long branchId, Long customerId, Lead lead, String kind, Long changeRequestId,
                        Long freezeId, String ghiChu, List<Dong> dong) {
        if (dong == null || dong.isEmpty()) throw ProblemException.badRequest("Đơn cần ít nhất một dòng.");
        Long tenantId = TenantContext.getCurrentTenantId();
        Tenant tenant = em.getReference(Tenant.class, tenantId);

        Integer maxSeq = orderRepository.findMaxOrderNoSequence(tenantId);
        Order order = Order.builder()
                .tenant(tenant)
                .orderNo(String.format("ORD-%05d", (maxSeq != null ? maxSeq : 0) + 1))
                .branch(em.getReference(Branch.class, branchId))
                .customer(em.getReference(Customer.class, customerId))
                .lead(lead)
                .createdBy(em.getReference(User.class, TenantContext.getCurrentUserId()))
                .channel("pos")
                .orderKind(kind)
                .changeRequestId(changeRequestId)
                .membershipFreezeId(freezeId)
                .status("confirmed")
                .soldAt(OffsetDateTime.now())
                .notes(ghiChu)
                .build();
        order = orderRepository.save(order);

        int lineNo = 0;
        for (Dong d : dong) {
            lineNo++;
            ProductVersion pv = d.phienBan();
            int qty = Math.max(1, d.soLuong());
            BigDecimal donGia = (d.donGia() != null ? d.donGia() : pv.getListPriceGross()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal taxRate = pv.getTaxRate() == null ? BigDecimal.ZERO : pv.getTaxRate();
            /* QĐ1: đơn giá (niêm yết, hoặc phí chuyển nhượng đã nhập) là tiền CHƯA VAT; thuế cộng thêm. */
            vn.vfl.crm.service.sales.pricing.ThueVat.Dong tien =
                    vn.vfl.crm.service.sales.pricing.ThueVat.dongDon(donGia, qty, BigDecimal.ZERO, BigDecimal.ZERO, taxRate);
            em.persist(OrderItem.builder()
                    .tenant(tenant).order(order).lineNo(lineNo)
                    .productVersion(pv)
                    .saleType("new")
                    .descriptionSnapshot(pv.getProduct().getName() + " v" + pv.getVersionNo())
                    .quantity(qty)
                    .unitPriceGross(donGia)
                    .discountRate(BigDecimal.ZERO)
                    .discountAmount(BigDecimal.ZERO)
                    .taxRate(taxRate)
                    .grossAmount(tien.gross())
                    .taxAmount(tien.tax())
                    .netAmount(tien.net())
                    .priceIncludesTax(false)
                    .isGift(false)
                    .bonusSessions(0).bonusDays(0).bonusMonths(0)
                    .build());
        }
        em.flush();
        auditService.log("Order", order.getId(), "CREATE", null,
                java.util.Map.of("kind", kind, "lines", dong.size()), branchId);
        return order;
    }

    /** Tổng phải thu (gồm thuế) của đơn. */
    @Transactional(readOnly = true)
    public BigDecimal tongPhaiThu(Long orderId) {
        BigDecimal v = em.createQuery(
                        "select coalesce(sum(i.grossAmount), 0) from OrderItem i where i.order.id = :o", BigDecimal.class)
                .setParameter("o", orderId).getSingleResult();
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Đã thu = phiếu thu đã xác minh − phiếu chi đã xác minh. */
    @Transactional(readOnly = true)
    public BigDecimal daThu(Long orderId) {
        BigDecimal v = em.createQuery(
                        "select coalesce(sum(case when p.direction = 'receipt' then p.amount else -p.amount end), 0) "
                        + "from Payment p where p.order.id = :o and p.status = 'confirmed'", BigDecimal.class)
                .setParameter("o", orderId).getSingleResult();
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    public record KetQuaThu(Long orderId, String receiptNo, BigDecimal soTien, BigDecimal daThu,
                            BigDecimal conLai, boolean daThuDu, boolean idempotentReplay) {}

    /**
     * Thu tiền cho đơn không qua hợp đồng: một phiếu thu đã xác minh.
     *
     * @param soTien null = thu đủ phần còn lại. Thu vượt số còn phải thu bị từ chối — xử lý thu
     *               thừa là việc của PAY-19 (QĐ13), không tự nhận tiền thừa ở đây.
     */
    @Transactional
    public KetQuaThu thuTien(Long orderId, String phuongThuc, BigDecimal soTien, String maThamChieu,
                             String ghiChu, String idempotencyKey) {
        Long tenantId = TenantContext.getCurrentTenantId();
        Order order = orderRepository.findByTenantIdAndId(tenantId, orderId)
                .orElseThrow(() -> ProblemException.notFound("Không tìm thấy đơn."));
        em.lock(order, LockModeType.PESSIMISTIC_WRITE);

        TenantUserPrincipal principal = TenantContext.getCurrentPrincipal();
        if (principal == null) throw new IllegalStateException("No authenticated principal in context");
        permissionEvaluator.requirePermission(principal, PERM_CONFIRM, order.getBranch().getId());

        String key = idempotencyKey == null || idempotencyKey.isBlank()
                ? null : idempotencyKey.trim();
        if (key != null) {
            var cu = paymentRepository.findByTenantIdAndIdempotencyKey(tenantId, key);
            if (cu.isPresent()) {
                if (!cu.get().getOrder().getId().equals(orderId)) {
                    throw ProblemException.conflict("Idempotency-Key đã dùng cho đơn khác.");
                }
                return ketQua(order, cu.get(), true);
            }
        }

        if (!"confirmed".equals(order.getStatus())) {
            throw new ProblemException(409, "Đơn đã hủy, không thu tiền được.", null, "ORDER_NOT_PAYABLE");
        }
        if ("contract".equals(order.getChannel())) {
            throw new ProblemException(409, "Đơn của hợp đồng thu tiền ở màn Hợp đồng.", null, "ORDER_NOT_PAYABLE");
        }
        String method = phuongThuc == null ? "cash" : phuongThuc.trim();
        if (!PHUONG_THUC.contains(method)) {
            throw ProblemException.field(400, "Phương thức không hợp lệ.", "phuongThuc",
                    "Chọn tiền mặt, chuyển khoản, thẻ hoặc khác.");
        }
        BigDecimal conLai = tongPhaiThu(orderId).subtract(daThu(orderId));
        if (conLai.signum() <= 0) {
            throw new ProblemException(409, "Đơn đã thu đủ.", null, "ORDER_ALREADY_PAID");
        }
        BigDecimal tien = soTien == null ? conLai : soTien.setScale(2, RoundingMode.HALF_UP);
        if (tien.signum() <= 0) {
            throw ProblemException.field(400, "Số tiền phải lớn hơn 0.", "soTien", "Số tiền phải lớn hơn 0.");
        }
        if (tien.compareTo(conLai) > 0) {
            throw ProblemException.field(400, "Thu vượt số còn phải thu.", "soTien",
                    "Còn phải thu " + conLai.toPlainString() + "đ.");
        }

        Integer maxSeq = paymentRepository.findMaxReceiptNoSequence(tenantId);
        OffsetDateTime luc = OffsetDateTime.now();
        User actor = em.getReference(User.class, TenantContext.getCurrentUserId());
        Payment payment = paymentRepository.save(Payment.builder()
                .tenant(em.getReference(Tenant.class, tenantId))
                .receiptNo(String.format("RCP-%05d", (maxSeq != null ? maxSeq : 0) + 1))
                .order(order)
                .direction("receipt")
                .method(method)
                .status("confirmed")
                .amount(tien)
                .paidAt(luc)
                .confirmedAt(luc)
                .receivedBy(actor)
                .confirmedBy(actor)
                .externalReference(maThamChieu)
                .idempotencyKey(key != null ? key : "don-" + orderId + "-" + java.util.UUID.randomUUID())
                .notes(ghiChu)
                .build());
        phanBoThanhToan.phanBo(payment, order);
        /* Cùng luật với phiếu thu của hợp đồng: tiền mặt bắt buộc vào ca đang mở (chặn thu khi CLB
           chưa mở ca), chuyển khoản / thẻ không qua két; rồi phát sự kiện để lập biên nhận. */
        paymentRepository.flush();
        ganCa.ganPhieuMoi(tenantId, order.getBranch().getId(), payment.getId(), method, "receipt");
        vn.vfl.crm.service.tien.SuKienTien.phat(suKienTien,
                new vn.vfl.crm.service.tien.KhoanThuDaXacNhan(tenantId, payment.getId(), orderId));
        auditService.log("Payment", payment.getId(), "RECORD_CONFIRM", null,
                java.util.Map.of("orderId", orderId, "amount", tien, "method", method),
                order.getBranch().getId());

        KetQuaThu kq = ketQua(order, payment, false);
        if (kq.daThuDu()) events.publishEvent(new DonDaThuDu(tenantId, orderId));
        return kq;
    }

    /** Hủy đơn chưa thu đồng nào. Đơn đã có tiền phải đi đường hoàn tiền (PAY-09). */
    @Transactional
    public void huyDonChuaThu(Order order, String lyDo) {
        if (daThu(order.getId()).signum() > 0) {
            throw new ProblemException(409, "Đơn đã thu tiền — hoàn tiền trước khi hủy.", null, "ORDER_HAS_PAYMENT");
        }
        order.setStatus("cancelled");
        order.setNotes(lyDo == null ? order.getNotes()
                : (order.getNotes() == null ? "" : order.getNotes() + "\n") + "Hủy: " + lyDo);
        auditService.log("Order", order.getId(), "CANCEL", "confirmed", "cancelled", order.getBranch().getId());
    }

    private KetQuaThu ketQua(Order order, Payment p, boolean replay) {
        BigDecimal tong = tongPhaiThu(order.getId());
        BigDecimal da = daThu(order.getId());
        BigDecimal con = tong.subtract(da).max(BigDecimal.ZERO);
        return new KetQuaThu(order.getId(), p.getReceiptNo(), p.getAmount(), da, con,
                con.signum() == 0, replay);
    }

    /**
     * Phiên bản đang bán được của một sản phẩm tại CLB: sản phẩm Đang bán, đúng loại, cửa sổ
     * hiệu lực chứa bây giờ (bản Nháp chưa tới ngày không bán được), CLB nằm trong phạm vi
     * (phạm vi rỗng = mọi CLB).
     */
    @Transactional(readOnly = true)
    public ProductVersion phienBanDangBan(Long productId, Long branchId, String productType, String field) {
        Long tenantId = TenantContext.getCurrentTenantId();
        OffsetDateTime now = OffsetDateTime.now();
        ProductVersion pv = em.createQuery(
                        "select v from ProductVersion v join fetch v.product p "
                        + "where v.tenant.id = :t and p.id = :p and v.validFrom <= :now "
                        + "and (v.validTo is null or v.validTo > :now) order by v.versionNo desc",
                        ProductVersion.class)
                .setParameter("t", tenantId).setParameter("p", productId).setParameter("now", now)
                .setMaxResults(1).getResultStream().findFirst()
                .orElseThrow(() -> ProblemException.field(400, "Sản phẩm không bán được lúc này.", field,
                        "Sản phẩm không có giá đang áp dụng."));
        if (!productType.equals(pv.getProduct().getProductType())) {
            throw ProblemException.field(400, "Sai loại sản phẩm.", field,
                    "service_fee".equals(productType) ? "Đơn phí chỉ gồm sản phẩm loại Phí dịch vụ."
                            : "Chọn một loại vé trải nghiệm.");
        }
        if (!Boolean.TRUE.equals(pv.getProduct().getIsActive())) {
            throw new ProblemException(409, "Sản phẩm đã ngừng bán.", null, "PRODUCT_NOT_AVAILABLE");
        }
        List<Long> clb = em.createQuery(
                        "select a.branch.id from PlanBranchAccess a where a.productVersion.id = :v", Long.class)
                .setParameter("v", pv.getId()).getResultList();
        if (!clb.isEmpty() && !clb.contains(branchId)) {
            throw new ProblemException(409, "Sản phẩm không bán tại CLB này.", null, "WRONG_CLUB");
        }
        return pv;
    }

    /** Dòng đơn theo thứ tự — cho bên gọi gắn vé vào đúng dòng. */
    @Transactional(readOnly = true)
    public List<OrderItem> dongCua(Long orderId) {
        return new ArrayList<>(em.createQuery(
                        "select i from OrderItem i where i.order.id = :o order by i.lineNo", OrderItem.class)
                .setParameter("o", orderId).getResultList());
    }
}
