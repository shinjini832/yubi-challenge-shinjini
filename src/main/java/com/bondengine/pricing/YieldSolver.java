package com.bondengine.pricing;

import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.CompoundingConvention;

/**
 * Deterministic, bracketed hybrid root-finder (Newton-Raphson with analytic derivative + bisection fallback)
 * for solving yield-to-maturity or spread from a target dirty price.
 */
public final class YieldSolver {

    /**
     * Convergence tolerance on the solved yield.
     */
    public static final double YIELD_TOLERANCE = 1e-12;

    /**
     * Maximum solver iterations before aborting.
     */
    public static final int MAX_ITERATIONS = 100;

    private static final int MAX_BRACKET_EXPANSIONS = 80;

    private YieldSolver() {
    }

    /**
     * Solves for yield {@code y} such that {@code sum(cashFlows[i] * DF(y, times[i])) == dirtyTarget}.
     *
     * @param cashFlows      future cash-flow amounts (all {@code >= 0}, at least one {@code > 0})
     * @param times          year fractions from settlement for each cash flow ({@code >= 0})
     * @param compounding    compounding strategy
     * @param yieldFrequency compounding periods per year (for periodic compounding)
     * @param dirtyTarget    strictly positive target dirty price
     * @param initialGuess   starting guess for yield (e.g. coupon rate)
     * @return solved yield within {@link #YIELD_TOLERANCE}
     * @throws YieldNotFoundException if no root can be bracketed or the solver fails to converge
     */
    public static double solve(
            double[] cashFlows,
            double[] times,
            CompoundingConvention compounding,
            int yieldFrequency,
            double dirtyTarget,
            double initialGuess) {
        if (!Double.isFinite(dirtyTarget) || dirtyTarget <= 0.0) {
            throw new YieldNotFoundException("Target dirty price must be finite and > 0, got: " + dirtyTarget);
        }
        if (cashFlows.length == 0 || cashFlows.length != times.length) {
            throw new YieldNotFoundException("Cannot solve yield with empty or mismatched cash flows");
        }

        double totalPositiveCf = 0.0;
        double maxT = 0.0;
        double cfAtZeroT = 0.0;
        for (int i = 0; i < cashFlows.length; i++) {
            totalPositiveCf += cashFlows[i];
            if (times[i] > maxT) {
                maxT = times[i];
            }
            if (times[i] == 0.0) {
                cfAtZeroT += cashFlows[i];
            }
        }
        if (totalPositiveCf <= 0.0) {
            throw new YieldNotFoundException("Total future cash flows must be > 0");
        }
        if (maxT == 0.0 || dirtyTarget <= cfAtZeroT) {
            if (maxT == 0.0 && Math.abs(dirtyTarget - cfAtZeroT) <= 1e-12) {
                return 0.0;
            }
            throw new YieldNotFoundException(
                    "Target dirty price (" + dirtyTarget + ") is unreachable for given cash-flow times");
        }

        double domainMin = switch (compounding.type()) {
            case PERIODIC -> -yieldFrequency + 1e-9;
            case SIMPLE -> (-1.0 / maxT) + 1e-9;
            case CONTINUOUS -> -1e9;
        };

        double low = Math.max(domainMin + 1e-7, Math.min(0.0, initialGuess - 0.1));
        if (low <= domainMin) {
            low = 0.5 * (domainMin + 0.0);
        }
        double high = Math.max(0.5, initialGuess + 0.5);

        double fLow = evalPrice(cashFlows, times, compounding, yieldFrequency, low) - dirtyTarget;
        for (int step = 0; step < MAX_BRACKET_EXPANSIONS && fLow < 0.0; step++) {
            low = switch (compounding.type()) {
                case PERIODIC, SIMPLE -> domainMin + 0.25 * (low - domainMin);
                case CONTINUOUS -> low < -1.0 ? low * 2.0 : low - 1.0;
            };
            if (low <= domainMin) {
                break;
            }
            fLow = evalPrice(cashFlows, times, compounding, yieldFrequency, low) - dirtyTarget;
            if (!Double.isFinite(fLow)) {
                // Overflow to +Inf still exceeds dirtyTarget; nudge slightly away from asymptote
                fLow = Double.POSITIVE_INFINITY;
                break;
            }
        }
        if (fLow < 0.0) {
            throw new YieldNotFoundException(
                    "Unable to bracket yield from below for target dirty price: " + dirtyTarget);
        }

        double fHigh = evalPrice(cashFlows, times, compounding, yieldFrequency, high) - dirtyTarget;
        for (int step = 0; step < MAX_BRACKET_EXPANSIONS && fHigh > 0.0; step++) {
            high = high > 0.0 ? high * 2.0 + 0.5 : 1.0;
            fHigh = evalPrice(cashFlows, times, compounding, yieldFrequency, high) - dirtyTarget;
        }
        if (fHigh > 0.0 || Double.isNaN(fHigh)) {
            throw new YieldNotFoundException(
                    "Unable to bracket yield from above for target dirty price: " + dirtyTarget);
        }

        if (fLow == 0.0) {
            return low;
        }
        if (fHigh == 0.0) {
            return high;
        }

        double y = (Double.isFinite(initialGuess) && initialGuess > low && initialGuess < high)
                ? initialGuess
                : 0.5 * (low + high);
        double prevWidth = high - low;
        int slowShrinkCount = 0;

        for (int iter = 0; iter < MAX_ITERATIONS; iter++) {
            double[] pvAndDeriv = evalPriceAndDerivative(cashFlows, times, compounding, yieldFrequency, y);
            double f = pvAndDeriv[0] - dirtyTarget;
            double df = pvAndDeriv[1];

            if (!Double.isFinite(f)) {
                y = 0.5 * (low + high);
                continue;
            }
            if (f == 0.0 || (high - low) <= YIELD_TOLERANCE) {
                return y;
            }

            if (f > 0.0) {
                low = y;
            } else {
                high = y;
            }

            double width = high - low;
            if (width <= YIELD_TOLERANCE) {
                return 0.5 * (low + high);
            }

            boolean useNewton = Double.isFinite(df) && df < -1e-300;
            double candidate = Double.NaN;
            if (useNewton) {
                candidate = y - f / df;
                if (!(candidate > low && candidate < high)) {
                    useNewton = false;
                }
            }

            if (width > 0.5 * prevWidth) {
                slowShrinkCount++;
            } else {
                slowShrinkCount = 0;
            }
            if (slowShrinkCount >= 2) {
                useNewton = false;
                slowShrinkCount = 0;
            }
            prevWidth = width;

            double yNext = useNewton ? candidate : 0.5 * (low + high);
            if (useNewton && Math.abs(yNext - y) <= YIELD_TOLERANCE * 0.5
                    && Math.abs(f) <= 1e-11 * Math.max(1.0, dirtyTarget)) {
                return yNext;
            }
            y = yNext;
        }

        double finalWidth = high - low;
        if (finalWidth <= 1e-9) {
            return 0.5 * (low + high);
        }
        throw new YieldNotFoundException(
                "Yield solver failed to converge within " + MAX_ITERATIONS
                        + " iterations; remaining bracket=[" + low + ", " + high + "]");
    }

    private static double evalPrice(
            double[] cashFlows,
            double[] times,
            CompoundingConvention compounding,
            int yieldFrequency,
            double y) {
        double sum = 0.0;
        for (int i = 0; i < cashFlows.length; i++) {
            sum += cashFlows[i] * compounding.discountFactor(y, times[i], yieldFrequency);
        }
        return sum;
    }

    private static double[] evalPriceAndDerivative(
            double[] cashFlows,
            double[] times,
            CompoundingConvention compounding,
            int yieldFrequency,
            double y) {
        double pv = 0.0;
        double dp = 0.0;
        for (int i = 0; i < cashFlows.length; i++) {
            double cf = cashFlows[i];
            double t = times[i];
            pv += cf * compounding.discountFactor(y, t, yieldFrequency);
            dp += cf * compounding.discountFactorDerivative(y, t, yieldFrequency);
        }
        return new double[] {pv, dp};
    }
}
