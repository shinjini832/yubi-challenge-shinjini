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

        private static void validateTime(double t) {
            if (t < 0.0 || !Double.isFinite(t)) {
                throw new IllegalArgumentException("yearFraction must be finite and >= 0: " + t);
            }
        }
    }
}
