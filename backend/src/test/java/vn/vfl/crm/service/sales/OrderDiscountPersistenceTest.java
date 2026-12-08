package vn.vfl.crm.service.sales;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import vn.vfl.crm.dto.sales.CreateOrderRequest;
import vn.vfl.crm.dto.sales.OrderItemRequest;
import vn.vfl.crm.dto.sales.OrderItemParticipantRequest;
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
import vn.vfl.crm.entity.sales.OrderItemParticipant;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.sales.contract.ContractDiscountService;
import vn.vfl.crm.service.sales.pricing.ContractPricing;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.PromotionEligibilityService;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * {@code POST /v1/orders} có thực sự LƯU nguồn giảm cấp hợp đồng không.
 *
 * <p>Trước đợt này, form hợp đồng gửi {@code discountSource} / {@code manualAmount} /
 * {@code quoteDigest} lên và backend <strong>bỏ qua im lặng</strong> — Jackson mặc định không
 * báo lỗi với trường lạ, nên FE nhận 200 và người bán tin rằng khoản giảm đã được ghi. Các ca
 * dưới đây là thứ ngăn điều đó quay lại.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class OrderDiscountPersistenceTest {

    private static final Long TENANT = 1L;
    private static final Long BRANCH = 7L;
    private static final Long USER = 55L;
    private static final Long CUSTOMER = 900L;
    private static final Long PV = 10L;

    @Mock private OrderRepository orderRepository;
    @Mock private OrderItemRepository orderItemRepository;
    @Mock private OrderItemParticipantRepository orderItemParticipantRepository;
    @Mock private CustomerRepository customerRepository;
    @Mock private ProductVersionRepository productVersionRepository;
    @Mock private AuditService auditService;
    @Mock private PromotionEligibilityService promotionEligibility;
    @Mock private ContractDiscountService contractDiscountService;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private PromotionRepository promotionRepository;
    /* Bộ kiểm điều kiện bán. Mock mặc định trả danh sách rỗng = "sản phẩm đủ điều kiện", nên
       các ca dưới đây vẫn nói đúng về khoản giảm chứ không bị một vi phạm danh mục cắt ngang.
       Chính bộ kiểm có bài test riêng ở OrderProductReadinessTest. */
    @Mock private vn.vfl.crm.service.catalog.ProductReadinessService productReadiness;

    /* SYS-01/08: kiểm người trả tiền / người dùng gói khi bán theo hợp đồng (SRS v1.0). */
    @Mock private vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    /* Company discount limits: these cases check the fixed 30% cap, so self-apply = ceiling = 30%. */
    @Mock private vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;

    @InjectMocks private OrderService service;

    @BeforeEach
    void setUp() {
        TenantUserPrincipal principal = new TenantUserPrincipal(
                USER, "sale@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(),
                Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        Tenant tenant = new Tenant();
        tenant.setId(TENANT);
        Branch branch = new Branch();
        branch.setId(BRANCH);
        branch.setTenant(tenant);
        vn.vfl.crm.entity.customer.Customer customer = new vn.vfl.crm.entity.customer.Customer();
        customer.setId(CUSTOMER);
        customer.setTenant(tenant);

        Product product = new Product();
        product.setId(5L);
        product.setName("Gói 12 tháng");
        product.setTenant(tenant);
        ProductVersion pv = new ProductVersion();
        pv.setId(PV);
        pv.setTenant(tenant);
        pv.setProduct(product);
        pv.setVersionNo(1);
        pv.setListPriceGross(new BigDecimal("20000000.00"));
        pv.setTaxRate(new BigDecimal("0.08"));
        pv.setMaxParticipants(4);

        given(productVersionRepository.findById(PV)).willReturn(Optional.of(pv));
        given(orderRepository.save(any())).willAnswer(i -> {
            Order o = i.getArgument(0);
            if (o.getId() == null) o.setId(700L);
            return o;
        });
        given(orderItemRepository.save(any())).willAnswer(i -> i.getArgument(0));
        given(duyetGiamTay.limits(any())).willReturn(new vn.vfl.crm.service.thamso.ThamSoTien.HanMucGiam(
                new BigDecimal("0.30"), new BigDecimal("0.30")));
        given(orderRepository.findMaxOrderNoSequence(TENANT)).willReturn(null);
        given(permissionEvaluator.hasPermission(any(), eq("CONTRACT_DISCOUNT_MANUAL"), anyLong()))
                .willReturn(true);
    }

    private CreateOrderRequest req(String source, String manualAmount, String reason, String digest) {
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(PV);
        item.setQuantity(1);

        CreateOrderRequest r = new CreateOrderRequest();
        r.setBranchId(BRANCH);
        r.setCustomerId(CUSTOMER);
        r.setItems(List.of(item));
        r.setDiscountSource(source);
        r.setManualAmount(manualAmount);
        r.setManualReason(reason);
        r.setQuoteDigest(digest);
        return r;
    }

    @Test
    @DisplayName("giảm nhập tay được LƯU, không bị bỏ qua im lặng")
    void giamNhapTayDuocLuu() {
        service.createOrder(req("manual", "6000000.00", "Khách cũ giới thiệu", null));

        ArgumentCaptor<Breakdown> bd = ArgumentCaptor.forClass(Breakdown.class);
        verify(contractDiscountService).chot(any(), bd.capture(), any(), any(), eq(USER));
        assertThat(bd.getValue().discountAmount()).isEqualByComparingTo(new BigDecimal("6000000.00"));
        assertThat(bd.getValue().manualReason()).isEqualTo("Khách cũ giới thiệu");
    }

    @Test
    @DisplayName("khoản giảm được PHÂN BỔ xuống dòng, không chỉ ghi ở bản ghi riêng")
    void khoanGiamPhanBoXuongDong() {
        // Nếu chỉ ghi contract_discounts mà không trừ vào dòng thì tổng đơn vẫn là giá gốc —
        // khách nhìn thấy một con số, sổ sách ghi một con số khác.
        service.createOrder(req("manual", "6000000.00", "Khách cũ", null));

        ArgumentCaptor<OrderItem> item = ArgumentCaptor.forClass(OrderItem.class);
        verify(orderItemRepository).save(item.capture());
        assertThat(item.getValue().getDiscountAmount())
                .isEqualByComparingTo(new BigDecimal("6000000.00"));
        // QĐ1: 20.000.000 − 6.000.000 = 14.000.000 chưa VAT; + VAT 8% = 15.120.000 khách trả.
        assertThat(item.getValue().getNetAmount())
                .isEqualByComparingTo(new BigDecimal("14000000.00"));
        assertThat(item.getValue().getGrossAmount())
                .isEqualByComparingTo(new BigDecimal("15120000.00"));
        assertThat(item.getValue().getPriceIncludesTax()).isFalse();
    }

    @Test
    @DisplayName("gross = net + tax vẫn đúng sau khi trừ khoản giảm hợp đồng")
    void grossBangNetCongThue() {
        service.createOrder(req("manual", "6000000.00", "Khách cũ", null));

        ArgumentCaptor<OrderItem> item = ArgumentCaptor.forClass(OrderItem.class);
        verify(orderItemRepository).save(item.capture());
        OrderItem i = item.getValue();
        assertThat(i.getNetAmount().add(i.getTaxAmount()))
                .as("ck_order_items_6")
                .isEqualByComparingTo(i.getGrossAmount());
    }

    @Test
    @DisplayName("Family: lưu đúng thứ tự người tham gia đã chốt trên dòng hợp đồng")
    void luuNguoiThamGiaFamily() {
        CreateOrderRequest request = req("none", null, null, null);
        request.getItems().get(0).setParticipants(List.of(
                new OrderItemParticipantRequest(CUSTOMER, null),
                new OrderItemParticipantRequest(901L, "Con")));
        var payer = new vn.vfl.crm.entity.customer.Customer();
        payer.setId(CUSTOMER);
        var child = new vn.vfl.crm.entity.customer.Customer();
        child.setId(901L);
        given(customerRepository.findByTenantIdAndId(TENANT, CUSTOMER)).willReturn(Optional.of(payer));
        given(customerRepository.findByTenantIdAndId(TENANT, 901L)).willReturn(Optional.of(child));

        service.createOrder(request);

        ArgumentCaptor<OrderItemParticipant> saved = ArgumentCaptor.forClass(OrderItemParticipant.class);
        verify(orderItemParticipantRepository, org.mockito.Mockito.times(2)).save(saved.capture());
        assertThat(saved.getAllValues()).extracting(OrderItemParticipant::getSeatNo)
                .containsExactly(1, 2);
        assertThat(saved.getAllValues()).extracting(p -> p.getCustomer().getId())
                .containsExactly(CUSTOMER, 901L);
        assertThat(saved.getAllValues().get(1).getRelationshipLabel()).isEqualTo("Con");
    }

    /**
     * Yêu cầu có giảm ở TỪNG DÒNG — nguồn giảm thứ ba mà trần 30% từng không nhìn thấy.
     *
     * @param rate   phần trăm giảm của dòng, 0–1
     * @param amount số tiền giảm tuyệt đối của dòng
     */
    private CreateOrderRequest reqDong(String rate, String amount,
                                       String source, String manualAmount) {
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(PV);
        item.setQuantity(1);
        if (rate != null) item.setDiscountRate(new BigDecimal(rate));
        if (amount != null) item.setDiscountAmount(new BigDecimal(amount));

        CreateOrderRequest r = new CreateOrderRequest();
        r.setBranchId(BRANCH);
        r.setCustomerId(CUSTOMER);
        r.setItems(List.of(item));
        r.setDiscountSource(source);
        r.setManualAmount(manualAmount);
        if (manualAmount != null) r.setManualReason("Khách quen");
        return r;
    }

    // ═══════════════════════════════════════════════════════════════════════════
    // Lách trần 30% qua giảm ở từng dòng — ba đường đã tạo được hợp đồng thật
    // (báo cáo kiểm thử 23/09). Trần chỉ chặn khoản giảm CẤP HỢP ĐỒNG, còn giảm
    // dòng đi thẳng vào order_items mà không qua bộ tính.
    // ═══════════════════════════════════════════════════════════════════════════

    @Test
    @DisplayName("giảm dòng 50% bị từ chối — trần tính cả giảm dòng, không riêng giảm cấp hợp đồng")
    void giamDongVuotTranBiTuChoi() {
        assertThatThrownBy(() -> service.createOrder(reqDong("0.50", null, null, null)))
                .hasMessageContaining("vượt trần 30%");
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("giảm dòng tuyệt đối 40% cũng bị từ chối, không chỉ giảm theo phần trăm")
    void giamDongTuyetDoiVuotTranBiTuChoi() {
        // 8.000.000 trên giá niêm yết 20.000.000 = 40%.
        assertThatThrownBy(() -> service.createOrder(reqDong(null, "8000000.00", null, null)))
                .hasMessageContaining("vượt trần 30%");
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("giảm tay 20% CỘNG giảm dòng 20% = 40% bị từ chối — hai nguồn cộng lại")
    void giamTayCongGiamDongVuotTran() {
        /* Ca nguy hiểm nhất: từng nguồn đều dưới trần, tổng thì không. Bản cũ chỉ nhìn thấy
           20% giảm tay vì giảm dòng không bao giờ được đưa vào bộ tính. */
        assertThatThrownBy(() ->
                service.createOrder(reqDong("0.20", null, "manual", "4000000.00")))
                .hasMessageContaining("vượt trần 30%");
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("giảm dòng 20% vẫn bán được — sửa lỗ lách không được chặn nhầm ca hợp lệ")
    void giamDongDuoiTranVanBanDuoc() {
        service.createOrder(reqDong("0.20", null, null, null));

        ArgumentCaptor<OrderItem> item = ArgumentCaptor.forClass(OrderItem.class);
        verify(orderItemRepository).save(item.capture());
        // 20.000.000 × (1 − 0,20) = 16.000.000 chưa VAT (ck_order_items_7 kiểm net); + VAT 8%.
        assertThat(item.getValue().getNetAmount()).isEqualByComparingTo("16000000.00");
        assertThat(item.getValue().getGrossAmount()).isEqualByComparingTo("17280000.00");
        // Không có khoản giảm CẤP HỢP ĐỒNG nào, nên không ghi bản ghi riêng.
        verify(contractDiscountService, never()).chot(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("digest lệch bị bắt cả khi nguồn giảm là none")
    void digestLechBiBatKhiNguonNone() {
        /* Cùng một nhánh return sớm đã bỏ qua trần cũng bỏ qua việc đối chiếu digest, nên một
           digest bịa vẫn lưu được hợp đồng. */
        CreateOrderRequest r = reqDong("0.10", null, null, null);
        r.setQuoteDigest("digest-bia-dat");

        assertThatThrownBy(() -> service.createOrder(r))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("QUOTE_CHANGED");
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("digest hợp đồng gia hạn dùng đúng loại, không bị tính lại như hợp đồng mới")
    void digestGiaHanDungDungLoaiHopDong() {
        CreateOrderRequest r = reqDong(null, null, null, null);
        r.setContractType("extension");
        // Bug log #39: an extension contract only sells PT packages.
        productVersionRepository.findById(PV).orElseThrow().getProduct().setProductType("pt_package");

        ContractPricing.Line line = new ContractPricing.Line(
                5L, PV, 1,
                new BigDecimal("20000000.00"), new BigDecimal("20000000.00"), null,
                new BigDecimal("0.08"));
        ContractPricing.Request pricing = new ContractPricing.Request(
                BRANCH, ContractPricing.ContractType.EXTENSION, List.of(line),
                ContractPricing.DiscountSource.NONE, null, null, null, true, false);
        r.setQuoteDigest(vn.vfl.crm.service.sales.pricing.ContractPricingCalculator
                .tinh(pricing, null).fingerprint());

        service.createOrder(r);

        verify(orderItemRepository).save(any());
    }

    @Test
    @DisplayName("bug log #39: an extension contract refuses a non-PT line on that line's product field")
    void extensionContractRefusesNonPtLine() {
        CreateOrderRequest r = reqDong(null, null, null, null);
        r.setContractType("extension");
        productVersionRepository.findById(PV).orElseThrow().getProduct().setProductType("membership");

        assertThatThrownBy(() -> service.createOrder(r))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class)
                .satisfies(e -> assertThat(((vn.vfl.crm.exception.FieldValidationException) e).getErrors())
                        .containsKey("items[0].productVersionId"));
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("vượt trần 30% bị từ chối ở chính lệnh tạo, không chỉ ở preview")
    void vuotTranBiTuChoiKhiTao() {
        // Ẩn ô nhập trên giao diện không ngăn được một request gửi thẳng.
        assertThatThrownBy(() -> service.createOrder(req("manual", "6000001.00", "Cố tình", null)))
                .hasMessageContaining("vượt trần 30%");
        verify(contractDiscountService, never()).chot(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("thiếu quyền giảm tay bị từ chối ở lệnh tạo")
    void thieuQuyenGiamTayBiTuChoi() {
        given(permissionEvaluator.hasPermission(any(), eq("CONTRACT_DISCOUNT_MANUAL"), anyLong()))
                .willReturn(false);

        assertThatThrownBy(() -> service.createOrder(req("manual", "1000000.00", "x", null)))
                .hasMessageContaining("CONTRACT_DISCOUNT_MANUAL");
        verify(contractDiscountService, never()).chot(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("quoteDigest lệch trả QUOTE_CHANGED, không ghi giá cũ")
    void digestLechTraQuoteChanged() {
        assertThatThrownBy(() ->
                service.createOrder(req("manual", "1000000.00", "x", "digest-cu-roi")))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("QUOTE_CHANGED");
        verify(contractDiscountService, never()).chot(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("không chọn nguồn giảm thì không ghi bản ghi giảm nào")
    void khongGiamThiKhongGhi() {
        service.createOrder(req(null, null, null, null));

        verify(contractDiscountService, never()).chot(any(), any(), any(), any(), anyLong());
    }

    @Test
    @DisplayName("nguồn giảm lạ bị từ chối, không lặng lẽ thành 'không giảm'")
    void nguonGiamLaBiTuChoi() {
        // Client định gửi "manual" mà gõ sai sẽ tạo ra hợp đồng không giảm giá trông như
        // thành công.
        assertThatThrownBy(() -> service.createOrder(req("manul", "1000000.00", "x", null)))
                .isInstanceOf(vn.vfl.crm.exception.FieldValidationException.class);
    }

    @Test
    @DisplayName("channel mặc định là 'contract', giá trị ck_orders_1 cho phép")
    void channelMacDinhHopLe() {
        // Mặc định cũ là "in_store" — giá trị DB từ chối, nên mọi lần tạo đơn không truyền
        // channel đều hỏng ở tầng ràng buộc.
        service.createOrder(req(null, null, null, null));

        ArgumentCaptor<Order> order = ArgumentCaptor.forClass(Order.class);
        verify(orderRepository, org.mockito.Mockito.atLeastOnce()).save(order.capture());
        assertThat(order.getAllValues().get(0).getChannel()).isEqualTo("contract");
    }

    @Test
    @DisplayName("chương trình khuyến mãi: eligibility được gọi, snapshot đi vào bản ghi")
    void chuongTrinhDuocKiemVaChup() {
        given(promotionEligibility.docNhieu(eq(TENANT), eq(List.of("5")), eq(BRANCH), any(), any()))
                .willReturn(List.of(new ContractPricing.Program(
                        5L, "KM20", "Giảm 20%", "percent", new BigDecimal("20"), List.of(5L))));
        vn.vfl.crm.entity.product.Promotion entity = new vn.vfl.crm.entity.product.Promotion();
        entity.setId(5L);
        Tenant t = new Tenant();
        t.setId(TENANT);
        entity.setTenant(t);
        given(promotionRepository.findById(5L)).willReturn(Optional.of(entity));

        CreateOrderRequest r = req("program", null, null, null);
        r.setPromotionId("5");
        service.createOrder(r);

        ArgumentCaptor<Breakdown> bd = ArgumentCaptor.forClass(Breakdown.class);
        verify(contractDiscountService).chot(any(), bd.capture(), any(), eq(entity), eq(USER));
        assertThat(bd.getValue().promotionCode()).isEqualTo("KM20");
        assertThat(bd.getValue().sourceDiscount())
                .isEqualByComparingTo(new BigDecimal("4000000.00"));
    }

    @Test
    @DisplayName("31/10: hai chương trình áp nối tiếp → hai dòng program, mỗi dòng đúng chương trình và số của nó")
    void haiChuongTrinhHaiDong() {
        given(promotionEligibility.docNhieu(eq(TENANT), eq(List.of("5", "6")), eq(BRANCH), any(), any()))
                .willReturn(List.of(
                        new ContractPricing.Program(5L, "KM10", "Giảm 10%", "percent", new BigDecimal("10"), List.of()),
                        new ContractPricing.Program(6L, "KM5", "Giảm 5%", "percent", new BigDecimal("5"), List.of())));
        Tenant t = new Tenant();
        t.setId(TENANT);
        vn.vfl.crm.entity.product.Promotion e5 = new vn.vfl.crm.entity.product.Promotion();
        e5.setId(5L);
        e5.setTenant(t);
        vn.vfl.crm.entity.product.Promotion e6 = new vn.vfl.crm.entity.product.Promotion();
        e6.setId(6L);
        e6.setTenant(t);
        given(promotionRepository.findById(5L)).willReturn(Optional.of(e5));
        given(promotionRepository.findById(6L)).willReturn(Optional.of(e6));

        CreateOrderRequest r = req("program", null, null, null);
        r.setPromotionIds(List.of("5", "6"));
        service.createOrder(r);

        ArgumentCaptor<Breakdown> bd = ArgumentCaptor.forClass(Breakdown.class);
        ArgumentCaptor<vn.vfl.crm.entity.product.Promotion> km =
                ArgumentCaptor.forClass(vn.vfl.crm.entity.product.Promotion.class);
        verify(contractDiscountService, org.mockito.Mockito.times(2))
                .chot(any(), bd.capture(), any(), km.capture(), eq(USER));
        assertThat(km.getAllValues()).containsExactly(e5, e6);
        assertThat(bd.getAllValues()).extracting(Breakdown::promotionCode).containsExactly("KM10", "KM5");
        // 20.000.000 × 10% = 2.000.000; còn 18.000.000 × 5% = 900.000
        assertThat(bd.getAllValues().get(0).sourceDiscount()).isEqualByComparingTo(new BigDecimal("2000000.00"));
        assertThat(bd.getAllValues().get(1).sourceDiscount()).isEqualByComparingTo(new BigDecimal("900000.00"));
    }
}
