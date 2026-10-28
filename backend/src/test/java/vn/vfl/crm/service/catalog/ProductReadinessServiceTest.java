package vn.vfl.crm.service.catalog;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.product.Product;
import vn.vfl.crm.entity.product.ProductVersion;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.repository.PlanBenefitRepository;
import vn.vfl.crm.repository.PlanBranchAccessRepository;
import vn.vfl.crm.repository.TenantRepository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

/**
 * Bộ kiểm "sản phẩm đã đủ điều kiện bán chưa".
 *
 * <h2>Vì sao bài test này tồn tại</h2>
 *
 * Mỗi phép kiểm ở đây đã tồn tại sẵn ở cuối luồng — và chính vì ở cuối nên nó chỉ nói không
 * <em>sau khi</em> khách đã trả tiền. Bài test vì thế không chỉ hỏi "có bắt được lỗi không" mà
 * hỏi "bắt được lỗi nào" theo MÃ, để một vi phạm mới thêm vào không lặng lẽ nuốt mất vi phạm
 * cũ, và để FE rẽ nhánh theo mã chứ không theo câu chữ tiếng Việt.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("Điều kiện bán của phiên bản sản phẩm")
class ProductReadinessServiceTest {

    private static final long TENANT = 7L;
    private static final long CLB = 3L;
    private static final long PV_ID = 500L;
    private static final OffsetDateTime BAY_GIO = OffsetDateTime.parse("2026-09-24T10:00:00+07:00");

    @Mock private PlanBenefitRepository planBenefitRepository;
    @Mock private PlanBranchAccessRepository planBranchAccessRepository;
    @Mock private TenantRepository tenantRepository;
    @org.mockito.Spy private ObjectMapper objectMapper = new ObjectMapper();
    @InjectMocks private ProductReadinessService service;

    // ═══════════════════════════════════════════════════════════════
    // Dữ liệu dựng sẵn — mặc định là một gói ĐỦ ĐIỀU KIỆN
    // ═══════════════════════════════════════════════════════════════

    /** Một phiên bản không vi phạm gì; từng bài test chỉ làm hỏng đúng một thứ. */
    private ProductVersion goiHopLe() {
        Tenant t = new Tenant();
        t.setId(TENANT);

        Product p = new Product();
        p.setId(1L);
        p.setName("Thẻ hội viên 12 tháng");
        p.setProductType("membership");

        ProductVersion pv = new ProductVersion();
        pv.setId(PV_ID);
        pv.setTenant(t);
        pv.setProduct(p);
        pv.setVersionNo(1);
        pv.setValidFrom(BAY_GIO.minusMonths(1));
        pv.setValidTo(null);
        pv.setListPriceGross(new BigDecimal("16000000.00"));
        pv.setTaxRate(new BigDecimal("0.080000"));
        pv.setDurationMonths(12);
        pv.setDurationDays(0);
        pv.setMaxParticipants(1);
        pv.setActivationPaymentRatio(BigDecimal.ONE);
        return pv;
    }

    /** Danh mục ở trạng thái đã khai đủ: có quyền lợi, có CLB, và CLB đó gồm CLB đang bán. */
    private void danhMucDayDu() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(2);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of(CLB, 4L));
    }

    private List<String> maViPham(ProductVersion pv) {
        return service.kiem(TENANT, pv, CLB, BAY_GIO).stream()
                .map(ProductReadinessService.ViPham::code).toList();
    }

    // ═══════════════════════════════════════════════════════════════
    // kiem()
    // ═══════════════════════════════════════════════════════════════

    @Test
    @DisplayName("gói khai đủ: không vi phạm nào")
    void goiKhaiDuThiSach() {
        danhMucDayDu();
        assertThat(maViPham(goiHopLe())).isEmpty();
    }

    @Test
    @DisplayName("phiên bản hết hiệu lực — valid_to là mốc LOẠI TRỪ, đúng lúc valid_to đã là hết")
    void hetHieuLuc() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setValidTo(BAY_GIO);
        assertThat(maViPham(pv)).contains(ProductReadinessService.PRICE_VERSION_EXPIRED);
    }

    @Test
    @DisplayName("phiên bản chưa tới ngày hiệu lực")
    void chuaToiNgay() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setValidFrom(BAY_GIO.plusDays(1));
        assertThat(maViPham(pv)).contains(ProductReadinessService.PRICE_VERSION_NOT_YET_VALID);
    }

    @Test
    @DisplayName("0 tháng + 0 ngày: gói hết hạn đúng lúc nó mở")
    void thieuThoiHan() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setDurationMonths(0);
        pv.setDurationDays(0);
        assertThat(maViPham(pv)).contains(ProductReadinessService.DURATION_MISSING);
    }

    @Test
    @DisplayName("gói nhiều người chưa đặt quotaPolicy (D13)")
    void familyThieuQuotaPolicy() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setMaxParticipants(4);
        pv.setQuotaPolicy(null);
        assertThat(maViPham(pv)).contains(ProductReadinessService.FAMILY_QUOTA_POLICY_MISSING);
    }

    @Test
    @DisplayName("gói nhiều người ĐÃ đặt quotaPolicy thì hợp lệ")
    void familyCoQuotaPolicy() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setMaxParticipants(4);
        pv.setQuotaPolicy("shared");
        assertThat(maViPham(pv)).isEmpty();
    }

    @Test
    @DisplayName("quotaPolicy giá trị lạ vẫn là chưa cấu hình — không nhận bừa một chuỗi bất kỳ")
    void quotaPolicyLa() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setMaxParticipants(2);
        pv.setQuotaPolicy("chia_deu");
        assertThat(maViPham(pv)).contains(ProductReadinessService.FAMILY_QUOTA_POLICY_MISSING);
    }

    @Test
    @DisplayName("tỷ lệ kích hoạt ngoài [0,1] — con số này được CHỤP xuống gói, sửa sau là quá muộn")
    void tyLeKichHoatSai() {
        danhMucDayDu();
        ProductVersion pv = goiHopLe();
        pv.setActivationPaymentRatio(new BigDecimal("1.50"));
        assertThat(maViPham(pv)).contains(ProductReadinessService.ACTIVATION_RATIO_INVALID);
    }

    @Test
    @DisplayName("chưa khai plan_benefits — gói cấp ra sẽ có 0 quyền lợi")
    void thieuQuyenLoi() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(0);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of(CLB));
        assertThat(maViPham(goiHopLe())).containsExactly(ProductReadinessService.BENEFITS_MISSING);
    }

    @Test
    @DisplayName("chưa khai plan_branch_access — việc lùi về CLB bán là phỏng đoán, phải nói ra")
    void thieuCLB() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(1);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of());
        assertThat(maViPham(goiHopLe())).containsExactly(ProductReadinessService.BRANCH_ACCESS_MISSING);
    }

    @Test
    @DisplayName("gói khai CLB khác: khách mua tại đây không vào được chính CLB này")
    void banOCLBKhongThuocPhamVi() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(1);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of(9L));
        assertThat(maViPham(goiHopLe())).containsExactly(ProductReadinessService.BRANCH_NOT_COVERED);
    }

    @Test
    @DisplayName("không truyền CLB: bỏ phép kiểm phạm vi, không tự bịa ra vi phạm")
    void khongTruyenCLB() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(1);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of(9L));

        List<String> ma = service.kiem(TENANT, goiHopLe(), null, BAY_GIO).stream()
                .map(ProductReadinessService.ViPham::code).toList();

        assertThat(ma).isEmpty();
    }

    @Test
    @DisplayName("hàng bán lẻ không sinh gói: không đòi thời hạn, quyền lợi hay CLB")
    void hangBanLeKhongDoiQuyenLoi() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(0);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of());

        ProductVersion pv = goiHopLe();
        pv.getProduct().setProductType("retail");
        pv.setDurationMonths(0);
        pv.setDurationDays(0);

        assertThat(maViPham(pv)).isEmpty();
    }

    @Test
    @DisplayName("hàng bán lẻ VẪN bị kiểm hiệu lực — giá hết hạn thì không bán được dù là loại gì")
    void hangBanLeVanKiemHieuLuc() {
        ProductVersion pv = goiHopLe();
        pv.getProduct().setProductType("retail");
        pv.setValidTo(BAY_GIO.minusDays(1));
        assertThat(maViPham(pv)).containsExactly(ProductReadinessService.PRICE_VERSION_EXPIRED);
    }

    @Test
    @DisplayName("nhiều vi phạm cùng lúc đều được báo — người sửa danh mục sửa một lượt")
    void baoHetViPham() {
        given(planBenefitRepository.countByTenantIdAndProductVersionId(TENANT, PV_ID)).willReturn(0);
        given(planBranchAccessRepository.branchIds(TENANT, PV_ID)).willReturn(List.of());

        ProductVersion pv = goiHopLe();
        pv.setDurationMonths(0);
        pv.setDurationDays(0);
        pv.setMaxParticipants(4);
        pv.setActivationPaymentRatio(new BigDecimal("-0.10"));

        assertThat(maViPham(pv)).containsExactlyInAnyOrder(
                ProductReadinessService.ACTIVATION_RATIO_INVALID,
                ProductReadinessService.DURATION_MISSING,
                ProductReadinessService.FAMILY_QUOTA_POLICY_MISSING,
                ProductReadinessService.BENEFITS_MISSING,
                ProductReadinessService.BRANCH_ACCESS_MISSING);
    }

    // ═══════════════════════════════════════════════════════════════
    // dangChan()
    // ═══════════════════════════════════════════════════════════════

    @Nested
    @DisplayName("Mức độ: chạy thử hay chặn")
    class MucDo {

        private void settings(String json) {
            Tenant t = new Tenant();
            t.setId(TENANT);
            t.setSettings(json);
            given(tenantRepository.findById(TENANT)).willReturn(Optional.of(t));
        }

        @Test
        @DisplayName("vắng cấu hình = chạy thử — mặc định CÓ CHỦ Ý, để bộ kiểm mới không làm đứng quầy")
        void vangCauHinhThiChayThu() {
            settings("{}");
            assertThat(service.dangChan(TENANT)).isFalse();
        }

        @Test
        @DisplayName("settings null = chạy thử")
        void settingsNull() {
            settings(null);
            assertThat(service.dangChan(TENANT)).isFalse();
        }

        @Test
        @DisplayName("enforced = true thì chặn")
        void batChan() {
            settings("{\"membership\":{\"productReadiness\":{\"enforced\":true}}}");
            assertThat(service.dangChan(TENANT)).isTrue();
        }

        @Test
        @DisplayName("khối có mặt nhưng enforced = false thì vẫn chạy thử")
        void khaiTuongMinhLaKhongChan() {
            settings("{\"membership\":{\"productReadiness\":{\"enforced\":false}}}");
            assertThat(service.dangChan(TENANT)).isFalse();
        }

        @Test
        @DisplayName("settings hỏng cú pháp KHÔNG bật chặn — một lỗi JSON không được làm dừng bán hàng")
        void settingsHongThiKhongChan() {
            settings("{ khong phai json");
            assertThat(service.dangChan(TENANT)).isFalse();
        }

        @Test
        @DisplayName("P02 đã cấu hình không kéo theo bật chặn: hai khối độc lập")
        void p02KhongKeoTheo() {
            settings("{\"membership\":{\"activation\":{\"configured\":true}}}");
            assertThat(service.dangChan(TENANT)).isFalse();
        }

        @Test
        @DisplayName("tenant không tồn tại thì không chặn")
        void khongCoTenant() {
            given(tenantRepository.findById(TENANT)).willReturn(Optional.empty());
            assertThat(service.dangChan(TENANT)).isFalse();
        }
    }
}
