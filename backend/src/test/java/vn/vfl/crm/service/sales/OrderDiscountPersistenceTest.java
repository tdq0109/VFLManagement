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
import vn.vfl.crm.entity.platform.Branch;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.sales.OrderItem;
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
    @Mock private ProductVersionRepository productVersionRepository;
    @Mock private AuditService auditService;
    @Mock private PromotionEligibilityService promotionEligibility;
    @Mock private ContractDiscountService contractDiscountService;
    @Mock private PermissionEvaluator permissionEvaluator;
    @Mock private PromotionRepository promotionRepository;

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

        given(productVersionRepository.findById(PV)).willReturn(Optional.of(pv));
        given(orderRepository.save(any())).willAnswer(i -> {
            Order o = i.getArgument(0);
            if (o.getId() == null) o.setId(700L);
            return o;
        });
        given(orderItemRepository.save(any())).willAnswer(i -> i.getArgument(0));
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
        assertThat(item.getValue().getGrossAmount())
                .isEqualByComparingTo(new BigDecimal("14000000.00"));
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
        given(promotionEligibility.doc(eq(TENANT), eq("5"), eq(BRANCH), any(), any()))
                .willReturn(new ContractPricing.Program(
                        5L, "KM20", "Giảm 20%", "percent", new BigDecimal("20"), List.of(5L)));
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
}
