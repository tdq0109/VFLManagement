package vn.vfl.crm.service.sales.pricing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.ProblemException;
import vn.vfl.crm.service.sales.pricing.ContractPricing.ContractType;
import vn.vfl.crm.service.sales.pricing.ContractPricing.DiscountSource;
import vn.vfl.crm.service.sales.pricing.ContractPricing.KetQuaCongDon;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Line;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Program;
import vn.vfl.crm.service.sales.pricing.ContractPricing.Request;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Rule of 03/12/2026: self-apply 30%, configurable hard ceiling (here 50%) reachable only with a manual discount. */
class ConfigurableDiscountCeilingTest {

    private static final BigDecimal SELF_APPLY = new BigDecimal("0.30");
    private static final BigDecimal CEILING = new BigDecimal("0.50");
    private static final Program KM20 = new Program(5L, "KM20", "Giảm 20%", "percent", new BigDecimal("20"), List.of());

    private static BigDecimal bd(long v) {
        return new BigDecimal(v).setScale(2);
    }

    /** One line, list price 10,000,000. */
    private static Request request(DiscountSource source, Long promotionId, Long manual) {
        Line l = new Line(1L, 10L, 1, bd(10_000_000), bd(10_000_000), null, BigDecimal.ZERO);
        return new Request(7L, ContractType.NEW, List.of(l), source, promotionId,
                manual == null ? null : bd(manual), manual == null ? null : "Khách quen", true, false,
                promotionId == null ? List.of() : List.of(promotionId));
    }

    private static KetQuaCongDon price(Request r, List<Program> programs, Long voucher) {
        return ContractPricingCalculator.tinhCongDon(r, programs, voucher == null ? null : bd(voucher),
                SELF_APPLY, CEILING);
    }

    @Test
    @DisplayName("promotion 20% + manual 20% = 40%: allowed up to the ceiling, cap is the ceiling amount")
    void manualMayGoPastSelfApplyLimit() {
        KetQuaCongDon kq = price(request(DiscountSource.PROGRAM, 5L, 2_000_000L), List.of(KM20), null);

        assertThat(kq.tongChiuTran()).isEqualByComparingTo(bd(4_000_000));
        assertThat(kq.tong().capAmount()).isEqualByComparingTo(bd(5_000_000));
    }

    @Test
    @DisplayName("promotion 20% + manual 31% = 51% > ceiling 50% → 409 DISCOUNT_CAP_EXCEEDED")
    void ceilingIsHard() {
        assertThatThrownBy(() -> price(request(DiscountSource.PROGRAM, 5L, 3_100_000L), List.of(KM20), null))
                .isInstanceOf(ProblemException.class)
                .hasMessageContaining("vượt trần 50%")
                .extracting(e -> ((ProblemException) e).getStatus())
                .isEqualTo(409);
    }

    @Test
    @DisplayName("without a manual discount the total stays within the self-apply limit (no approval path)")
    void promotionAndVoucherAloneStayWithinSelfApply() {
        // 20% promotion + 1,100,000 voucher = 31% and no manual row to approve.
        assertThatThrownBy(() -> price(request(DiscountSource.PROGRAM, 5L, null), List.of(KM20), 1_100_000L))
                .hasMessageContaining("vượt trần 30%");
    }

    @Test
    @DisplayName("old overload keeps the fixed 30% cap")
    void oldOverloadUnchanged() {
        assertThatThrownBy(() -> ContractPricingCalculator.tinhCongDon(
                request(DiscountSource.PROGRAM, 5L, 2_000_000L), KM20, null))
                .hasMessageContaining("vượt trần 30%");
    }
}
