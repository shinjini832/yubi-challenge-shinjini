package com.bondengine.convention;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Deterministic compounding strategy for discount factors and yield derivatives using {@link StrictMath}.
 */
public interface CompoundingConvention {

    /**
     * Returns the compounding type key.
     *
     * @return compounding type
     */
    CompoundingType type();

    /**
     * Computes discount factor {@code DF(t)} for yield {@code y}, year fraction {@code t >= 0},
     * and compounding frequency {@code periodsPerYear >= 1}.
     *
     * @param yield          annualized decimal yield (e.g. 0.05 for 5%)
     * @param yearFraction   time in years {@code t >= 0}
     * @param periodsPerYear compounding periods per year (must be {@code >= 1} for periodic)
     * @return discount factor
     */
    double discountFactor(double yield, double yearFraction, int periodsPerYear);

    /**
     * Computes the first derivative {@code d(DF)/dy} with respect to yield {@code y}.
     *
     * @param yield          annualized decimal yield
     * @param yearFraction   time in years {@code t >= 0}
     * @param periodsPerYear compounding periods per year
     * @return first derivative of discount factor with respect to yield
     */
    double discountFactorDerivative(double yield, double yearFraction, int periodsPerYear);

    /**
     * Computes the second derivative {@code d^2(DF)/dy^2} with respect to yield {@code y}.
     *
     * @param yield          annualized decimal yield
     * @param yearFraction   time in years {@code t >= 0}
     * @param periodsPerYear compounding periods per year
     * @return second derivative of discount factor with respect to yield
     */
    double discountFactorSecondDerivative(double yield, double yearFraction, int periodsPerYear);

    /**
     * Evaluates aggregate PV, time-weighted PV (for Macaulay duration), first price derivative
     * {@code dP/dy}, and second price derivative {@code d^2P/dy^2} in a single pass, sharing
     * transcendental evaluations across value and derivatives.
     *
     * @param yield          annualized decimal yield
     * @param periodsPerYear compounding periods per year
     * @param cashFlows      cash-flow amounts
     * @param times          year fractions corresponding to {@code cashFlows}
     * @param out4           4-element array receiving {@code [pvSum, weightedT, dPdy, d2Pdy2]}
     */
    void evaluatePriceAndRisk(
            double yield, int periodsPerYear, double[] cashFlows, double[] times, double[] out4);

    /**
     * Evaluates aggregate PV and first price derivative {@code dP/dy} in a single pass.
     *
     * @param yield          annualized decimal yield
     * @param periodsPerYear compounding periods per year
     * @param cashFlows      cash-flow amounts
     * @param times          year fractions corresponding to {@code cashFlows}
     * @param out2           2-element array receiving {@code [pvSum, dPdy]}
     */
    void evaluatePriceAndFirstDerivative(
            double yield, int periodsPerYear, double[] cashFlows, double[] times, double[] out2);

    /**
     * Registry lookup for compounding conventions.
     *
     * @param type compounding type
     * @return strategy instance
     */
    static CompoundingConvention forType(CompoundingType type) {
        if (type == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "CompoundingType must not be null");
        }
        CompoundingConvention convention = RegistryHolder.REGISTRY.get(type);
        if (convention == null) {
            throw new InvalidTermSheetException(ErrorCode.UNSUPPORTED_CONVENTION, "Unsupported compounding: " + type);
        }
        return convention;
    }

    /**
     * Holder for immutable enum-keyed strategy registry.
     */
    final class RegistryHolder {
        private static final Map<CompoundingType, CompoundingConvention> REGISTRY;

        static {
            EnumMap<CompoundingType, CompoundingConvention> map = new EnumMap<>(CompoundingType.class);
            map.put(CompoundingType.PERIODIC, new PeriodicCompounding());
            map.put(CompoundingType.SIMPLE, new SimpleCompounding());
            map.put(CompoundingType.CONTINUOUS, new ContinuousCompounding());
            REGISTRY = Collections.unmodifiableMap(map);
        }

        private RegistryHolder() {
        }
    }

    /**
     * Street/periodic compounding: {@code (1 + y / f)^(-f * t)}.
     */
    final class PeriodicCompounding implements CompoundingConvention {
        @Override
        public CompoundingType type() {
            return CompoundingType.PERIODIC;
        }

        @Override
        public double discountFactor(double yield, double t, int f) {
            validateInputs(t, f);
            double base = 1.0 + yield / f;
            if (base <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + yield);
            }
            return StrictMath.pow(base, -f * t);
        }

        @Override
        public double discountFactorDerivative(double yield, double t, int f) {
            validateInputs(t, f);
            double base = 1.0 + yield / f;
            if (base <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + yield);
            }
            return -t * StrictMath.pow(base, -f * t - 1.0);
        }

        @Override
        public double discountFactorSecondDerivative(double yield, double t, int f) {
            validateInputs(t, f);
            double base = 1.0 + yield / f;
            if (base <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + yield);
            }
            return t * (t + 1.0 / f) * StrictMath.pow(base, -f * t - 2.0);
        }

        @Override
        public void evaluatePriceAndRisk(
                double yield, int f, double[] cashFlows, double[] times, double[] out4) {
            if (f < 1) {
                throw new IllegalArgumentException("periodsPerYear must be >= 1: " + f);
            }
            double base = 1.0 + yield / f;
            if (base <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + yield);
            }
            double invBase = 1.0 / base;
            double invBaseSq = invBase * invBase;
            double invF = 1.0 / f;

            double pvSum = 0.0;
            double weightedT = 0.0;
            double dPdy = 0.0;
            double d2Pdy2 = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                if (t < 0.0 || !Double.isFinite(t)) {
                    throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
                }
                double cf = cashFlows[i];
                double df = t == 0.0 ? 1.0 : StrictMath.pow(base, -f * t);
                double pv = cf * df;
                pvSum += pv;
                weightedT += t * pv;
                dPdy += cf * (-t * df * invBase);
                d2Pdy2 += cf * (t * (t + invF) * df * invBaseSq);
            }
            out4[0] = pvSum;
            out4[1] = weightedT;
            out4[2] = dPdy;
            out4[3] = d2Pdy2;
        }

        @Override
        public void evaluatePriceAndFirstDerivative(
                double yield, int f, double[] cashFlows, double[] times, double[] out2) {
            if (f < 1) {
                throw new IllegalArgumentException("periodsPerYear must be >= 1: " + f);
            }
            double base = 1.0 + yield / f;
            if (base <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + yield);
            }
            double invBase = 1.0 / base;
            double pvSum = 0.0;
            double dPdy = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                if (t < 0.0 || !Double.isFinite(t)) {
                    throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
                }
                double cf = cashFlows[i];
                double df = t == 0.0 ? 1.0 : StrictMath.pow(base, -f * t);
                pvSum += cf * df;
                dPdy += cf * (-t * df * invBase);
            }
            out2[0] = pvSum;
            out2[1] = dPdy;
        }

        private static void validateInputs(double t, int f) {
            if (t < 0.0 || !Double.isFinite(t)) {
                throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
            }
            if (f < 1) {
                throw new IllegalArgumentException("periodsPerYear must be >= 1: " + f);
            }
        }
    }

    /**
     * Simple compounding: {@code 1 / (1 + y * t)}.
     */
    final class SimpleCompounding implements CompoundingConvention {
        @Override
        public CompoundingType type() {
            return CompoundingType.SIMPLE;
        }

        @Override
        public double discountFactor(double yield, double t, int f) {
            validateTime(t);
            double denom = 1.0 + yield * t;
            if (denom <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates simple compounding domain (1 + y*t <= 0): " + yield);
            }
            return 1.0 / denom;
        }

        @Override
        public double discountFactorDerivative(double yield, double t, int f) {
            validateTime(t);
            double denom = 1.0 + yield * t;
            if (denom <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates simple compounding domain (1 + y*t <= 0): " + yield);
            }
            return -t / (denom * denom);
        }

        @Override
        public double discountFactorSecondDerivative(double yield, double t, int f) {
            validateTime(t);
            double denom = 1.0 + yield * t;
            if (denom <= 0.0) {
                throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                        "Yield violates simple compounding domain (1 + y*t <= 0): " + yield);
            }
            return (2.0 * t * t) / (denom * denom * denom);
        }

        @Override
        public void evaluatePriceAndRisk(
                double yield, int f, double[] cashFlows, double[] times, double[] out4) {
            double pvSum = 0.0;
            double weightedT = 0.0;
            double dPdy = 0.0;
            double d2Pdy2 = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                validateTime(t);
                double denom = 1.0 + yield * t;
                if (denom <= 0.0) {
                    throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                            "Yield violates simple compounding domain (1 + y*t <= 0): " + yield);
                }
                double inv = 1.0 / denom;
                double inv2 = inv * inv;
                double cf = cashFlows[i];
                double pv = cf * inv;
                pvSum += pv;
                weightedT += t * pv;
                dPdy += cf * (-t * inv2);
                d2Pdy2 += cf * (2.0 * t * t * inv2 * inv);
            }
            out4[0] = pvSum;
            out4[1] = weightedT;
            out4[2] = dPdy;
            out4[3] = d2Pdy2;
        }

        @Override
        public void evaluatePriceAndFirstDerivative(
                double yield, int f, double[] cashFlows, double[] times, double[] out2) {
            double pvSum = 0.0;
            double dPdy = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                validateTime(t);
                double denom = 1.0 + yield * t;
                if (denom <= 0.0) {
                    throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD,
                            "Yield violates simple compounding domain (1 + y*t <= 0): " + yield);
                }
                double inv = 1.0 / denom;
                double cf = cashFlows[i];
                pvSum += cf * inv;
                dPdy += cf * (-t * inv * inv);
            }
            out2[0] = pvSum;
            out2[1] = dPdy;
        }

        private static void validateTime(double t) {
            if (t < 0.0 || !Double.isFinite(t)) {
                throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
            }
        }
    }

    /**
     * Continuous compounding: {@code exp(-y * t)}.
     */
    final class ContinuousCompounding implements CompoundingConvention {
        @Override
        public CompoundingType type() {
            return CompoundingType.CONTINUOUS;
        }

        @Override
        public double discountFactor(double yield, double t, int f) {
            validateTime(t);
            return StrictMath.exp(-yield * t);
        }

        @Override
        public double discountFactorDerivative(double yield, double t, int f) {
            validateTime(t);
            return -t * StrictMath.exp(-yield * t);
        }

        @Override
        public double discountFactorSecondDerivative(double yield, double t, int f) {
            validateTime(t);
            return t * t * StrictMath.exp(-yield * t);
        }

        @Override
        public void evaluatePriceAndRisk(
                double yield, int f, double[] cashFlows, double[] times, double[] out4) {
            double pvSum = 0.0;
            double weightedT = 0.0;
            double dPdy = 0.0;
            double d2Pdy2 = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                validateTime(t);
                double df = t == 0.0 ? 1.0 : StrictMath.exp(-yield * t);
                double cf = cashFlows[i];
                double pv = cf * df;
                pvSum += pv;
                weightedT += t * pv;
                dPdy += cf * (-t * df);
                d2Pdy2 += cf * (t * t * df);
            }
            out4[0] = pvSum;
            out4[1] = weightedT;
            out4[2] = dPdy;
            out4[3] = d2Pdy2;
        }

        @Override
        public void evaluatePriceAndFirstDerivative(
                double yield, int f, double[] cashFlows, double[] times, double[] out2) {
            double pvSum = 0.0;
            double dPdy = 0.0;
            for (int i = 0; i < cashFlows.length; i++) {
                double t = times[i];
                validateTime(t);
                double df = t == 0.0 ? 1.0 : StrictMath.exp(-yield * t);
                double cf = cashFlows[i];
                pvSum += cf * df;
                dPdy += cf * (-t * df);
            }
            out2[0] = pvSum;
            out2[1] = dPdy;
        }

        private static void validateTime(double t) {
            if (t < 0.0 || !Double.isFinite(t)) {
                throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
            }
        }
    }
}
