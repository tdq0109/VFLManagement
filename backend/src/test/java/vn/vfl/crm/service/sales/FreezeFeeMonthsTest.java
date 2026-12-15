package vn.vfl.crm.service.sales;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class FreezeFeeMonthsTest {

    private static final OffsetDateTime START = OffsetDateTime.of(2026, 12, 1, 3, 0, 0, 0, ZoneOffset.UTC);

    @Test
    @DisplayName("freeze fee is charged per started month of 30 days, at least one")
    void startedMonths() {
        assertThat(PhiYeuCauService.freezeMonths(START, START.plusDays(1))).isEqualTo(1);
        assertThat(PhiYeuCauService.freezeMonths(START, START.plusDays(30))).isEqualTo(1);
        assertThat(PhiYeuCauService.freezeMonths(START, START.plusDays(31))).isEqualTo(2);
        assertThat(PhiYeuCauService.freezeMonths(START, START.plusDays(90))).isEqualTo(3);
        assertThat(PhiYeuCauService.freezeMonths(START, START)).isEqualTo(1);
    }
}
