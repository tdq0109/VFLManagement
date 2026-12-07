package vn.vfl.crm.service.sales;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.repository.*;
import vn.vfl.crm.security.TenantUserPrincipal;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.catalog.ProductReadinessService;
import vn.vfl.crm.service.catalog.ProductReadinessService.ViPham;
import vn.vfl.crm.service.sales.contract.ContractDiscountService;
import vn.vfl.crm.service.sales.pricing.PromotionEligibilityService;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Lệnh tạo đơn có tôn trọng bộ kiểm điều kiện bán không.
 *
 * <h2>Vì sao phải có bài test riêng cho lệnh ghi</h2>
 *
 * Preview đã gọi cùng bộ kiểm, nhưng preview là thứ người dùng NHÌN thấy chứ không phải thứ
 * được ghi: không gì buộc client gọi preview trước, và giữa hai lần gọi thì danh mục có thể đã
 * đổi. Một bộ kiểm chỉ chạy ở preview là một bộ kiểm không có hiệu lực.
 *
 * <h2>Và vì sao có ca "chạy thử thì cho qua"</h2>
 *
 * Mặc định chưa chặn là quyết định có chủ ý — bật chặn ngay sẽ dừng bán toàn bộ danh mục hiện
 * có, vì chưa phiên bản nào khai {@code plan_benefits}. Cái mặc định ấy phải được một bài test
 * giữ, nếu không lần sửa sau sẽ vô tình biến nó thành chặn và làm đứng quầy.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Tạo đơn: điều kiện bán của sản phẩm")
class OrderProductReadinessTest {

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
    @Mock private ProductReadinessService productReadiness;

    /* SYS-01/08: kiểm người trả tiền / người dùng gói khi bán theo hợp đồng (SRS v1.0). */
    @Mock private vn.vfl.crm.service.customer.HoSoKhachService hoSoKhach;

    /* Company discount limits: fixed 30% like before. */

    @Mock private vn.vfl.crm.service.sales.giamtay.DuyetGiamTayService duyetGiamTay;


    @InjectMocks private OrderService service;

    @BeforeEach
    void setUp() {
        given(duyetGiamTay.limits(any())).willReturn(new vn.vfl.crm.service.thamso.ThamSoTien.HanMucGiam(
                new BigDecimal("0.30"), new BigDecimal("0.30")));
        TenantUserPrincipal principal = new TenantUserPrincipal(
                USER, "sale@vfl.vn", "x", true,
                List.of(new TenantUserPrincipal.TenantInfo(TENANT, "VFL", "VFL")),
                TENANT, "VFL", Set.of("STAFF"), Set.of(),
                Map.of(BRANCH, Set.of("STAFF")));
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));

        Tenant tenant = new Tenant();
        tenant.setId(TENANT);

        Product product = new Product();
        product.setId(5L);
        product.setName("Gói 12 tháng");
        product.setProductType("membership");
        product.setTenant(tenant);

        ProductVersion pv = new ProductVersion();
        pv.setId(PV);
        pv.setTenant(tenant);
        pv.setProduct(product);
        pv.setVersionNo(1);
        pv.setListPriceGross(new BigDecimal("20000000.00"));
        pv.setTaxRate(new BigDecimal("0.08"));

        given(productVersionRepository.findById(PV)).willReturn(Optional.of(pv));
        given(orderRepository.findMaxOrderNoSequence(TENANT)).willReturn(null);
        given(orderRepository.save(any())).willAnswer(i -> {
            Order o = i.getArgument(0);
            if (o.getId() == null) o.setId(700L);
            return o;
        });
        given(orderItemRepository.save(any())).willAnswer(i -> i.getArgument(0));
    }

    private CreateOrderRequest don() {
        OrderItemRequest item = new OrderItemRequest();
        item.setProductVersionId(PV);
        item.setQuantity(1);

        CreateOrderRequest r = new CreateOrderRequest();
        r.setBranchId(BRANCH);
        r.setCustomerId(CUSTOMER);
        r.setItems(List.of(item));
        return r;
    }

    private void viPham(ViPham... vp) {
        given(productReadiness.kiem(eq(TENANT), any(), any(), any(OffsetDateTime.class)))
                .willReturn(List.of(vp));
    }

    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("đã bật chặn: sản phẩm thiếu quyền lợi thì KHÔNG bán được, và không ghi dòng nào")
    void batChanThiTuChoi() {
        given(productReadiness.dangChan(TENANT)).willReturn(true);
        viPham(new ViPham(ProductReadinessService.BENEFITS_MISSING,
                "Phiên bản sản phẩm chưa khai quyền lợi nào (plan_benefits)."));

        assertThatThrownBy(() -> service.createOrder(don()))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("Sản phẩm chưa đủ điều kiện bán");
        verify(orderItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("lỗi trỏ đúng dòng hàng, để người bán biết bỏ dòng nào ra")
    void loiTroDungDong() {
        given(productReadiness.dangChan(TENANT)).willReturn(true);
        viPham(new ViPham(ProductReadinessService.DURATION_MISSING, "Thời hạn gói chưa xác định."));

        assertThatThrownBy(() -> service.createOrder(don()))
                .isInstanceOfSatisfying(ProblemException.class, e ->
                        assertThat(e.getErrors()).containsKey("items[0].productVersionId"));
    }

    @Test
    @DisplayName("báo HẾT vi phạm của một dòng trong một lần, không dừng ở cái đầu tiên")
    void baoHetViPhamMotLuot() {
        given(productReadiness.dangChan(TENANT)).willReturn(true);
        viPham(new ViPham(ProductReadinessService.DURATION_MISSING, "Thời hạn gói chưa xác định."),
               new ViPham(ProductReadinessService.BENEFITS_MISSING, "Chưa khai quyền lợi."),
               new ViPham(ProductReadinessService.BRANCH_ACCESS_MISSING, "Chưa khai CLB."));

        assertThatThrownBy(() -> service.createOrder(don()))
                .isInstanceOfSatisfying(ProblemException.class, e ->
                        assertThat(e.getErrors().get("items[0].productVersionId")).hasSize(3));
    }

    @Test
    @DisplayName("chưa bật chặn: vẫn bán được — mặc định chạy thử, để bộ kiểm mới không làm đứng quầy")
    void chuaBatChanThiVanBan() {
        given(productReadiness.dangChan(TENANT)).willReturn(false);
        viPham(new ViPham(ProductReadinessService.BENEFITS_MISSING, "Chưa khai quyền lợi."));

        assertThatCode(() -> service.createOrder(don())).doesNotThrowAnyException();
        verify(orderItemRepository).save(any());
    }

    @Test
    @DisplayName("sản phẩm đủ điều kiện thì đi tiếp bình thường")
    void duDieuKienThiDiTiep() {
        given(productReadiness.dangChan(TENANT)).willReturn(true);
        given(productReadiness.kiem(eq(TENANT), any(), any(), any(OffsetDateTime.class)))
                .willReturn(List.of());

        assertThatCode(() -> service.createOrder(don())).doesNotThrowAnyException();
        verify(orderItemRepository).save(any());
    }

    @Test
    @DisplayName("bộ kiểm nhận đúng CLB bán — phạm vi CLB không kiểm được nếu truyền nhầm")
    void truyenDungCLB() {
        given(productReadiness.dangChan(TENANT)).willReturn(false);

        service.createOrder(don());

        verify(productReadiness).kiem(eq(TENANT), any(), eq(BRANCH), any(OffsetDateTime.class));
    }

    @Test
    @DisplayName("mức độ đọc MỘT lần cho cả đơn, không mỗi dòng một lần")
    void docMucDoMotLan() {
        given(productReadiness.dangChan(TENANT)).willReturn(false);

        OrderItemRequest hai = new OrderItemRequest();
        hai.setProductVersionId(PV);
        hai.setQuantity(1);
        CreateOrderRequest r = don();
        r.setItems(List.of(r.getItems().get(0), hai));

        service.createOrder(r);

        verify(productReadiness, org.mockito.Mockito.times(1)).dangChan(TENANT);
    }
}
