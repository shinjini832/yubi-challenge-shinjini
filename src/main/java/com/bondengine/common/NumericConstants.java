package com.bondengine.common;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Shared numeric constants and deterministic rounding utilities aligned with ADR-0002.
 */
public final class NumericConstants {

    /**
     * Internal decimal scale used for cash-flow and intermediate decimal calculations.
     */
    public static final int INTERNAL_SCALE = 10;

    /**
     * Default decimal scale for external monetary, yield, and risk outputs.
     */
    public static final int DEFAULT_OUTPUT_SCALE = 8;

    /**
     * IEEE 754R Decimal128 context (34 significant digits, half-even rounding) for intermediate division.
     */
    public static final MathContext CALC_CONTEXT = MathContext.DECIMAL128;

    /**
     * Canonical rounding mode across all financial outputs.
     */
    public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_EVEN;

    private NumericConstants() {
    }

    /**
     * Rounds a decimal value to {@link #INTERNAL_SCALE} using {@link #ROUNDING_MODE}.
     *
     * @param value input value
     * @return scaled decimal
     */
    public static BigDecimal roundInternal(BigDecimal value) {
        Objects.requireNonNull(value, "value must not be null");
        return value.setScale(INTERNAL_SCALE, ROUNDING_MODE);
    }

    /**
     * Rounds a decimal value to {@link #DEFAULT_OUTPUT_SCALE} using {@link #ROUNDING_MODE}.
     *
     * @param value input value
     * @return scaled decimal
     */
    public static BigDecimal roundOutput(BigDecimal value) {
        return roundOutput(value, DEFAULT_OUTPUT_SCALE);
    }

    /**
     * Rounds a decimal value to an explicit output scale using {@link #ROUNDING_MODE}.
     *
     * @param value input value
     * @param scale target non-negative scale
     * @return scaled decimal
     */
    public static BigDecimal roundOutput(BigDecimal value, int scale) {
        Objects.requireNonNull(value, "value must not be null");
        if (scale < 0) {
            throw new IllegalArgumentException("scale must be non-negative: " + scale);
        }
        return value.setScale(scale, ROUNDING_MODE);
    }

    /**
     * Safely converts a finite IEEE-754 {@code double} into a {@link BigDecimal} rounded to {@link #DEFAULT_OUTPUT_SCALE}.
     *
     * @param value finite double value
     * @return converted decimal rounded with {@link #ROUNDING_MODE}
     * @throws IllegalArgumentException if {@code value} is NaN or infinite
     */
    public static BigDecimal toOutputDecimal(double value) {
        return toOutputDecimal(value, DEFAULT_OUTPUT_SCALE);
    }

    /**
     * Safely converts a finite IEEE-754 {@code double} into a {@link BigDecimal} rounded to {@code scale}.
     *
     * @param value finite double value
     * @param scale target non-negative scale
     * @return converted decimal rounded with {@link #ROUNDING_MODE}
     * @throws IllegalArgumentException if {@code value} is NaN or infinite, or {@code scale < 0}
     */
    public static BigDecimal toOutputDecimal(double value, int scale) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite floating-point value cannot be converted: " + value);
        }
        return roundOutput(BigDecimal.valueOf(value), scale);
    }

    /**
     * Divides two {@link BigDecimal} values using {@link #CALC_CONTEXT}.
     *
     * @param numerator   dividend
     * @param denominator divisor (must be non-zero)
     * @return quotient computed under {@link #CALC_CONTEXT}
     */
    public static BigDecimal divide(BigDecimal numerator, BigDecimal denominator) {
        Objects.requireNonNull(numerator, "numerator must not be null");
        Objects.requireNonNull(denominator, "denominator must not be null");
        if (denominator.signum() == 0) {
            throw new IllegalArgumentException("Division by zero");
        }
        return numerator.divide(denominator, CALC_CONTEXT);
    }
}
