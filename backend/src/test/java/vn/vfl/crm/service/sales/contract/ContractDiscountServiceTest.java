package vn.vfl.crm.service.sales.contract;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import vn.vfl.crm.entity.product.Promotion;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.Order;
import vn.vfl.crm.entity.tenant.Tenant;
import vn.vfl.crm.exception.StateConflictException;
import vn.vfl.crm.repository.ContractDiscountRepository;
import vn.vfl.crm.service.sales.pricing.ContractPricing;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Breakdown;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricingCalculator;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Chốt nguồn giảm giá khi xác nhận bán.
 *
 * <p>Ba luật được kiểm ở đây, mỗi luật có một hậu quả tiền cụ thể nếu sai: preview cũ không
 * được dùng để chốt, chương trình phải được chụp lại chứ không trỏ tới, và một đơn có tối đa một
 * dòng MỖI NGUỒN (đợt C: KM + giảm tay cộng dồn).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ContractDiscountServiceTest {

    private static final Long TENANT = 1L;
    private static final Long ORDER = 700L;
    private static final Long ACTOR = 55L;

    @Mock private ContractDiscountRepository repository;
    @InjectMocks private ContractDiscountService service;

    private Order order() {
        Tenant t = new Tenant();
        t.setId(TENANT);
        Order o = new Order();
        o.setId(ORDER);
        o.setTenant(t);
        return o;
    }

    private static BigDecimal bd(long v) {
        return new BigDecimal(v).setScale(2);
    }

    /** Một breakdown thật, tính bằng chính calculator — không phải số bịa trong test. */
    private Breakdown breakdown(DiscountSource source, BigDecimal manual, String reason,
                                ContractPricing.Program program) {
        ContractPricing.Line line = new ContractPricing.Line(
                1L, 10L, 1, bd(20_000_000), bd(20_000_000), null, new BigDecimal("0.08"));
        ContractPricing.Request req = new ContractPricing.Request(
                7L, ContractPricing.ContractType.NEW, List.of(line), source,
                program == null ? null : program.id(), manual, reason, true, false);
        return ContractPricingCalculator.tinh(req, program);
    }

    @Test
    @DisplayName("preview cũ không chốt được: digest lệch trả QUOTE_CHANGED")
    void previewCuTraQuoteChanged() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(1_000_000), "Khách quen", null);

        assertThatThrownBy(() ->
                service.chot(order(), bd, "digest-tu-lan-preview-truoc", null, ACTOR))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("QUOTE_CHANGED");

        // Quan trọng hơn mã lỗi: không có gì được ghi.
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("digest khớp thì chốt được")
    void digestKhopThiChot() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(1_000_000), "Khách quen", null);
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of());
        given(repository.save(any())).willAnswer(i -> i.getArgument(0));

        Optional<ContractDiscount> res = service.chot(order(), bd, bd.fingerprint(), null, ACTOR);

        assertThat(res).isPresent();
        assertThat(res.get().getDiscountAmount()).isEqualByComparingTo(bd(1_000_000));
    }

    @Test
    @DisplayName("FE chưa preview (digest null) vẫn chốt được — BE là nguồn tính")
    void chuaPreviewVanChotDuoc() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(1_000_000), "Khách quen", null);
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of());
        given(repository.save(any())).willAnswer(i -> i.getArgument(0));

        assertThat(service.chot(order(), bd, null, null, ACTOR)).isPresent();
    }

    @Test
    @DisplayName("chương trình được CHỤP LẠI, không chỉ trỏ tới")
    void chuongTrinhDuocChupLai() {
        ContractPricing.Program program = new ContractPricing.Program(
                5L, "KM20", "Giảm 20% gói A", "percent", new BigDecimal("20"), List.of(1L));
        Breakdown bd = breakdown(DiscountSource.PROGRAM, null, null, program);

        Promotion entity = new Promotion();
        entity.setId(5L);
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of());
        given(repository.save(any())).willAnswer(i -> i.getArgument(0));

        service.chot(order(), bd, bd.fingerprint(), entity, ACTOR);

        ArgumentCaptor<ContractDiscount> saved = ArgumentCaptor.forClass(ContractDiscount.class);
        verify(repository).save(saved.capture());
        ContractDiscount cd = saved.getValue();

        // Sửa chương trình gốc sau này không được đổi tiền của hợp đồng đã ký, nên các giá trị
        // này phải nằm trên chính bản ghi chứ không đọc ngược qua khoá ngoại.
        assertThat(cd.getPromotionCodeSnapshot()).isEqualTo("KM20");
        assertThat(cd.getPromotionNameSnapshot()).isEqualTo("Giảm 20% gói A");
        assertThat(cd.getPromotionKindSnapshot()).isEqualTo("percent");
        assertThat(cd.getPromotionValueSnapshot()).isEqualByComparingTo(new BigDecimal("20"));
        assertThat(cd.getSource()).isEqualTo("program");
        assertThat(cd.getPromotion()).isSameAs(entity);
    }

    @Test
    @DisplayName("trần và base được lưu cùng khoản giảm, không tính lại lúc đọc")
    void tranVaBaseDuocLuu() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(6_000_000), "Sếp duyệt", null);
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of());
        given(repository.save(any())).willAnswer(i -> i.getArgument(0));

        service.chot(order(), bd, bd.fingerprint(), null, ACTOR);

        ArgumentCaptor<ContractDiscount> saved = ArgumentCaptor.forClass(ContractDiscount.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getBaseAmount()).isEqualByComparingTo(bd(20_000_000));
        assertThat(saved.getValue().getCapAmount()).isEqualByComparingTo(bd(6_000_000));
        assertThat(saved.getValue().getEffectiveRate())
                .isEqualByComparingTo(new BigDecimal("0.300000"));
    }

    @Test
    @DisplayName("gọi lại cùng số tiền là retry: trả bản cũ, không ghi thêm")
    void goiLaiCungSoTienLaRetry() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(1_000_000), "Khách quen", null);
        ContractDiscount cu = ContractDiscount.builder()
                .id(9L)
                .source("manual")
                .discountAmount(bd(1_000_000))
                .baseAmount(bd(20_000_000))
                .build();
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of(cu));

        Optional<ContractDiscount> res = service.chot(order(), bd, bd.fingerprint(), null, ACTOR);

        assertThat(res).containsSame(cu);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("gọi lại ra số tiền KHÁC là xung đột, không ghi đè")
    void goiLaiKhacSoTienLaXungDot() {
        // Hai sự thật về tiền của cùng một hợp đồng. Đoán bừa cái nào đúng là cách tạo ra tiền
        // không có thật, nên dừng lại và báo.
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(2_000_000), "Khách quen", null);
        ContractDiscount cu = ContractDiscount.builder()
                .id(9L)
                .source("manual")
                .discountAmount(bd(1_000_000))
                .baseAmount(bd(20_000_000))
                .build();
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of(cu));

        assertThatThrownBy(() -> service.chot(order(), bd, bd.fingerprint(), null, ACTOR))
                .isInstanceOf(StateConflictException.class)
                .extracting(e -> ((StateConflictException) e).getCode())
                .isEqualTo("IDEMPOTENCY_CONFLICT");
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("không có khoản giảm cấp hợp đồng thì không tạo bản ghi rỗng")
    void khongGiamThiKhongTaoBanGhi() {
        Breakdown bd = breakdown(DiscountSource.NONE, null, null, null);
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of());

        assertThat(service.chot(order(), bd, bd.fingerprint(), null, ACTOR)).isEmpty();
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("đơn đã có dòng KM vẫn ghi được dòng giảm tay — mỗi nguồn một dòng (đợt C)")
    void moiNguonMotDong() {
        Breakdown bd = breakdown(DiscountSource.MANUAL, bd(1_000_000), "Khách quen", null);
        ContractDiscount km = ContractDiscount.builder()
                .id(8L)
                .source("program")
                .discountAmount(bd(2_000_000))
                .baseAmount(bd(20_000_000))
                .build();
        given(repository.findAllByTenantIdAndOrderIdOrderByIdAsc(TENANT, ORDER)).willReturn(List.of(km));
        given(repository.save(any())).willAnswer(i -> i.getArgument(0));

        Optional<ContractDiscount> res = service.chot(order(), bd, bd.fingerprint(), null, ACTOR);

        assertThat(res).isPresent();
        assertThat(res.get().getSource()).isEqualTo("manual");
        verify(repository).save(any());
    }

    @Test
    @DisplayName("chương trình đã dùng thì báo đã dùng — để chặn xoá")
    void chuongTrinhDaDungThiBao() {
        given(repository.existsByTenantIdAndPromotionId(TENANT, 5L)).willReturn(true);
        assertThat(service.daDuocDung(TENANT, 5L)).isTrue();

        given(repository.existsByTenantIdAndPromotionId(TENANT, 6L)).willReturn(false);
        assertThat(service.daDuocDung(TENANT, 6L)).isFalse();
    }
}
