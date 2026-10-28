package vn.vfl.crm.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import vn.vfl.crm.exception.StaleVersionException;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;

class VersionCheckTest {

    private static final OffsetDateTime V1 = OffsetDateTime.of(2026, 9, 17, 10, 0, 0, 0, ZoneOffset.ofHours(7));
    private static final OffsetDateTime V2 = OffsetDateTime.of(2026, 9, 17, 10, 0, 1, 0, ZoneOffset.ofHours(7));

    @Test
    @DisplayName("Matching versions → no exception")
    void matchingVersions() {
        assertThatCode(() -> VersionCheck.assertNotStale(V1, V1))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Same instant different offset → no exception (isEqual)")
    void sameInstantDifferentOffset() {
        OffsetDateTime utc = V1.withOffsetSameInstant(ZoneOffset.UTC);
        assertThatCode(() -> VersionCheck.assertNotStale(V1, utc))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Stale version → throws StaleVersionException")
    void staleVersion() {
        assertThatThrownBy(() -> VersionCheck.assertNotStale(V2, V1))
                .isInstanceOf(StaleVersionException.class)
                .extracting("expectedVersion")
                .isEqualTo(V1);
    }

    @Test
    @DisplayName("Null expected → skip check (first-writer-wins)")
    void nullExpectedSkipsCheck() {
        assertThatCode(() -> VersionCheck.assertNotStale(V1, null))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Null actual + non-null expected → throws")
    void nullActualThrows() {
        assertThatThrownBy(() -> VersionCheck.assertNotStale(null, V1))
                .isInstanceOf(StaleVersionException.class);
    }
}
