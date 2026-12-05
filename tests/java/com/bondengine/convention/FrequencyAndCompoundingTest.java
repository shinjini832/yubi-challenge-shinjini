package com.bondengine.convention;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class FrequencyAndCompoundingTest {

    @Test
    void frequencyExposesPeriodsAndMonths() {
        assertThat(Frequency.ANNUAL.periodsPerYear()).isEqualTo(1);
        assertThat(Frequency.ANNUAL.monthsPerPeriod()).isEqualTo(12);
        assertThat(Frequency.SEMI_ANNUAL.periodsPerYear()).isEqualTo(2);
        assertThat(Frequency.QUARTERLY.periodsPerYear()).isEqualTo(4);
        assertThat(Frequency.MONTHLY.periodsPerYear()).isEqualTo(12);
        assertThat(Frequency.ZERO.isZeroCoupon()).isTrue();
        assertThat(Frequency.ZERO.periodsPerYear()).isZero();
    }

    @Test
    void compoundingDerivativesMatchCentralFiniteDifferences() {
        double y = 0.065;
        double t = 3.75;
        int freq = 2;
        double h1 = 1e-6;
        double h2 = 1e-4;

        for (CompoundingType type : CompoundingType.values()) {
            CompoundingConvention conv = CompoundingConvention.forType(type);
            double dfPlus1 = conv.discountFactor(y + h1, t, freq);
            double dfMinus1 = conv.discountFactor(y - h1, t, freq);
            double fdFirst = (dfPlus1 - dfMinus1) / (2.0 * h1);

            double dfPlus2 = conv.discountFactor(y + h2, t, freq);
            double dfMinus2 = conv.discountFactor(y - h2, t, freq);
            double dfMid = conv.discountFactor(y, t, freq);
            double fdSecond = (dfPlus2 - 2.0 * dfMid + dfMinus2) / (h2 * h2);

            assertThat(conv.discountFactorDerivative(y, t, freq))
                    .as("1st derivative for %s", type)
                    .isCloseTo(fdFirst, within(1e-8));
            assertThat(conv.discountFactorSecondDerivative(y, t, freq))
                    .as("2nd derivative for %s", type)
                    .isCloseTo(fdSecond, within(1e-5));
        }
    }
}
