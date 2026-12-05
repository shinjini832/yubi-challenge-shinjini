package com.bondengine.convention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class DayCountConventionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void thirty360VariantsHandleFebruaryMonthEndsAnd31stDayRules() {
        DayCountConvention us = DayCountRegistry.get(DayCountType.THIRTY_360_US);
        DayCountConvention euro = DayCountRegistry.get(DayCountType.THIRTY_E_360);

        // Feb 28 (non-leap) to Mar 31:
        // 30/360 US checks d2 == 31 against original d1 (28 < 30), then maps Feb 28 -> 30 => 31 days.
        // 30E/360 does not adjust Feb 28, only maps Mar 31 -> 30 => 32 days.
        assertThat(us.dayCount(LocalDate.of(2023, 2, 28), LocalDate.of(2023, 3, 31))).isEqualTo(31L);
        assertThat(euro.dayCount(LocalDate.of(2023, 2, 28), LocalDate.of(2023, 3, 31))).isEqualTo(32L);
        assertThat(us.dayCount(LocalDate.of(2024, 2, 29), LocalDate.of(2025, 2, 28))).isEqualTo(360L);
        assertThat(euro.dayCount(LocalDate.of(2024, 2, 29), LocalDate.of(2025, 2, 28))).isEqualTo(359L);
    }

    @Test
    void actualActualIsdaSplitsAcrossLeapAndNonLeapYears() {
        DayCountConvention isda = DayCountRegistry.get(DayCountType.ACT_ACT_ISDA);
        // 2023-10-15 to 2024-04-15: 78 days in 2023 (/365) + 105 days in 2024 (/366)
        double expected = (78.0 / 365.0) + (105.0 / 366.0);
        assertThat(isda.yearFraction(LocalDate.of(2023, 10, 15), LocalDate.of(2024, 4, 15)))
                .isCloseTo(expected, within(1e-14));
        assertThat(isda.yearFraction(LocalDate.of(2024, 1, 1), LocalDate.of(2025, 1, 1)))
                .isCloseTo(1.0, within(1e-15));
    }

    @Test
    void actualActualIcmaUsesReferencePeriodForStubs() {
        DayCountConvention icma = DayCountRegistry.get(DayCountType.ACT_ACT_ICMA);
        LocalDate refStart = LocalDate.of(2025, 1, 15);
        LocalDate refEnd = LocalDate.of(2025, 7, 15); // 181 days, semi-annual (0.5 yr)
        LocalDate accruedEnd = LocalDate.of(2025, 4, 10); // 85 days
        double expected = 0.5 * (85.0 / 181.0);
        assertThat(icma.yearFraction(refStart, accruedEnd, refStart, refEnd))
                .isCloseTo(expected, within(1e-14));
    }

    @Test
    void matchesAllQuantLibGoldenVectors() throws IOException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/daycount_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors).isNotNull();
            assertThat(vectors.size()).isGreaterThan(100);

            for (JsonNode entry : vectors) {
                DayCountType type = DayCountType.valueOf(entry.get("convention").asText());
                DayCountConvention convention = DayCountRegistry.get(type);
                LocalDate start = LocalDate.parse(entry.get("start").asText());
                LocalDate end = LocalDate.parse(entry.get("end").asText());
                LocalDate refStart = LocalDate.parse(entry.get("refStart").asText());
                LocalDate refEnd = LocalDate.parse(entry.get("refEnd").asText());

                long expectedDays = entry.get("dayCount").asLong();
                double expectedYf = entry.get("yearFraction").asDouble();
                String label = entry.get("label").asText() + " [" + type + "]";

                assertThat(convention.dayCount(start, end))
                        .as("dayCount for %s", label)
                        .isEqualTo(expectedDays);
                assertThat(convention.yearFraction(start, end, refStart, refEnd))
                        .as("yearFraction for %s", label)
                        .isCloseTo(expectedYf, within(1e-12));
            }
        }
    }
}
