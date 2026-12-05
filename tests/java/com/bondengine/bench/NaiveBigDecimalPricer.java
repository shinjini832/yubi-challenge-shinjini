package com.bondengine.bench;

import com.bondengine.common.NumericConstants;
import com.bondengine.convention.CompoundingType;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.BondFlowSupport;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Pure {@link BigDecimal} (34-digit {@link MathContext#DECIMAL128}) reference pricer using
 * argument-reduced Taylor series for {@code ln} and {@code exp}. Used as the Phase 9 baseline
 * to measure hybrid {@code double + StrictMath} speedups and maximum numeric deviation.
 */
public final class NaiveBigDecimalPricer {

    private static final MathContext MC = MathContext.DECIMAL128;
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final BigDecimal LN2 = lnSeries(TWO);

    private NaiveBigDecimalPricer() {
    }

    /**
     * Computes dirty and clean price using pure {@link BigDecimal} discounting.
     *
     * @return array {@code [cleanPrice, dirtyPrice]}
     */
    public static BigDecimal[] price(
            TermSheet ts, LocalDate settlementDate, Yield yield, ScheduleService scheduleService) {
        Bond bond = Bond.of(ts);
        BondFlowSupport.ProjectedFlows projected = BondFlowSupport.project(bond, settlementDate, scheduleService);

        int freq = yield.compoundingFrequency().periodsPerYear() > 0
                ? yield.compoundingFrequency().periodsPerYear()
                : 1;
        BigDecimal y = yield.rate();
        BigDecimal pvSum = BigDecimal.ZERO;

        for (int i = 0; i < projected.amounts().length; i++) {
            BigDecimal cf = BigDecimal.valueOf(projected.amounts()[i]);
            BigDecimal t = BigDecimal.valueOf(projected.times()[i]);
            BigDecimal df = discountFactor(y, t, freq, yield.compounding());
            pvSum = pvSum.add(cf.multiply(df, MC), MC);
        }

        BigDecimal dirty = NumericConstants.roundOutput(pvSum);
        BigDecimal accrued = NumericConstants.roundOutput(projected.accruedInterest());
        BigDecimal clean = dirty.subtract(accrued);
        return new BigDecimal[] {clean, dirty};
    }

    private static BigDecimal discountFactor(
            BigDecimal y, BigDecimal t, int freq, CompoundingType compounding) {
        if (t.signum() == 0) {
            return BigDecimal.ONE;
        }
        return switch (compounding) {
            case PERIODIC -> {
                BigDecimal f = BigDecimal.valueOf(freq);
                BigDecimal base = BigDecimal.ONE.add(y.divide(f, MC), MC);
                BigDecimal exponent = f.multiply(t, MC).negate();
                yield exp(exponent.multiply(ln(base), MC));
            }
            case SIMPLE -> BigDecimal.ONE.divide(BigDecimal.ONE.add(y.multiply(t, MC), MC), MC);
            case CONTINUOUS -> exp(y.multiply(t, MC).negate());
        };
    }

    private static BigDecimal exp(BigDecimal x) {
        int k = (int) Math.floor(x.divide(LN2, MC).doubleValue());
        BigDecimal r = x.subtract(LN2.multiply(BigDecimal.valueOf(k), MC), MC);

        BigDecimal sum = BigDecimal.ONE;
        BigDecimal term = BigDecimal.ONE;
        for (int n = 1; n <= 40; n++) {
            term = term.multiply(r, MC).divide(BigDecimal.valueOf(n), MC);
            sum = sum.add(term, MC);
            if (term.abs().compareTo(new BigDecimal("1e-34")) < 0) {
                break;
            }
        }
        if (k >= 0) {
            return sum.multiply(TWO.pow(k, MC), MC);
        }
        return sum.divide(TWO.pow(-k, MC), MC);
    }

    private static BigDecimal ln(BigDecimal x) {
        int shift = 0;
        BigDecimal scaled = x;
        while (scaled.compareTo(TWO) >= 0) {
            scaled = scaled.divide(TWO, MC);
            shift++;
        }
        while (scaled.compareTo(BigDecimal.ONE) < 0) {
            scaled = scaled.multiply(TWO, MC);
            shift--;
        }
        BigDecimal lnScaled = lnSeries(scaled);
        if (shift == 0) {
            return lnScaled;
        }
        return lnScaled.add(LN2.multiply(BigDecimal.valueOf(shift), MC), MC);
    }

    private static BigDecimal lnSeries(BigDecimal z) {
        // Series ln(z) = 2 * sum_{k=0..} u^(2k+1) / (2k+1), where u = (z - 1) / (z + 1)
        BigDecimal u = z.subtract(BigDecimal.ONE, MC)
                .divide(z.add(BigDecimal.ONE, MC), MC);
        BigDecimal u2 = u.multiply(u, MC);
        BigDecimal power = u;
        BigDecimal sum = u;
        for (int k = 1; k <= 50; k++) {
            power = power.multiply(u2, MC);
            BigDecimal term = power.divide(BigDecimal.valueOf(2L * k + 1L), MC);
            sum = sum.add(term, MC);
            if (term.abs().compareTo(new BigDecimal("1e-34")) < 0) {
                break;
            }
        }
        return sum.multiply(TWO, MC);
    }
}
