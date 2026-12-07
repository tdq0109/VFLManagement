package vn.vfl.crm.service.sales.giamtay;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.vfl.crm.entity.sales.ContractDiscount;
import vn.vfl.crm.entity.sales.DiscountApprovalRequest;
import vn.vfl.crm.repository.DiscountApprovalRequestRepository;
import vn.vfl.crm.security.authorization.PermissionEvaluator;
import vn.vfl.crm.service.AuditService;
import vn.vfl.crm.service.catalog.voucher.TraLuotVoucherService;
import vn.vfl.crm.service.sales.contract.ContractDiscountService;
import vn.vfl.crm.service.thamso.ThamSoTien;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

/** Approval compares the TOTAL discount with the self-apply limit, the same for every role. */
class DiscountApprovalRuleTest {

    private static final ThamSoTien.HanMucGiam LIMITS =
            new ThamSoTien.HanMucGiam(new BigDecimal("0.30"), new BigDecimal("0.50"));

    @ParameterizedTest(name = "total {0} of 10,000,000 → needs approval: {1}")
    @CsvSource({
            "800000,  false",   // the reported case: 8% manual discount
            "3000000, false",   // exactly at the limit
            "3001000, true",
            "4500000, true",
    })
    @DisplayName("total discount vs self-apply limit")
    void classify(long total, boolean needsApproval) {
        var pl = DuyetGiamTayService.phanLoai(new BigDecimal(10_000_000), new BigDecimal(total), LIMITS);

        assertThat(pl.canDuyet()).isEqualTo(needsApproval);
        assertThat(pl.cap()).isEqualTo(needsApproval ? "L1" : null);
    }

    @Test
    @DisplayName("a request still pending from the old 5% rule no longer blocks an 8% quote")
    void oldPendingRequestDoesNotBlock() {
        ContractDiscount manual = ContractDiscount.builder()
                .source("manual").baseAmount(new BigDecimal("10000000.00"))
                .sourceDiscount(new BigDecimal("800000.00")).discountAmount(new BigDecimal("800000.00"))
                .pricingFingerprint("fp").build();
        DiscountApprovalRequest pending = DiscountApprovalRequest.builder()
                .status("pending").requestedAmount(new BigDecimal("800000.00")).pricingFingerprint("fp").build();

        DiscountApprovalRequestRepository repository = mock(DiscountApprovalRequestRepository.class);
        ContractDiscountService discounts = mock(ContractDiscountService.class);
        ThamSoTien thamSo = mock(ThamSoTien.class);
        TraLuotVoucherService vouchers = mock(TraLuotVoucherService.class);
        given(discounts.giamTayCuaDon(any(), any())).willReturn(Optional.of(manual));
        given(discounts.cuaDon(any(), any())).willReturn(List.of(manual));
        given(vouchers.giamDaTieu(any(), any())).willReturn(BigDecimal.ZERO);
        given(thamSo.hanMucGiam(any())).willReturn(LIMITS);
        given(repository.findByTenantIdAndOrderIdOrderByRequestedAtDesc(any(), any())).willReturn(List.of(pending));

        DuyetGiamTayService service = new DuyetGiamTayService(repository, discounts,
                mock(PermissionEvaluator.class), thamSo, mock(AuditService.class), vouchers);

        assertThat(service.tinhTrang(1L, 2L)).isEqualTo(DuyetGiamTayService.TinhTrang.KHONG_CAN);
    }
}
