package com.bondengine.domain;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;

/**
 * Immutable annualized yield representation with explicit compounding convention and frequency.
 *
 * @param rate                 annualized decimal yield (e.g. {@code 0.05} for 5%)
 * @param compounding          compounding convention
 * @param compoundingFrequency compounding frequency (must have {@code periodsPerYear >= 1} for periodic compounding)
 */
public record Yield(
        BigDecimal rate,
        CompoundingType compounding,
        Frequency compoundingFrequency) {

    /**
     * Validates yield rate and compounding parameters.
     */
    public Yield {
        if (rate == null) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD, "Yield rate must not be null");
        }
        if (compounding == null) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD, "CompoundingType must not be null");
        }
        if (compoundingFrequency == null) {
            throw new InvalidTermSheetException(ErrorCode.INVALID_YIELD, "Compounding frequency must not be null");
        }
        if (compounding == CompoundingType.PERIODIC) {
            if (compoundingFrequency.periodsPerYear() < 1) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_YIELD,
                        "Periodic compounding requires frequency >= 1 period/year, got: " + compoundingFrequency);
            }
            double base = 1.0 + rate.doubleValue() / compoundingFrequency.periodsPerYear();
            if (base <= 0.0 || !Double.isFinite(base)) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_YIELD,
                        "Yield violates periodic compounding domain (1 + y/f <= 0): " + rate);
            }
        }
    }

    /**
     * Creates a street-convention periodic yield.
     *
     * @param rate      annualized decimal rate
     * @param frequency compounding frequency
     * @return yield record
     */
    public static Yield periodic(BigDecimal rate, Frequency frequency) {
        return new Yield(rate, CompoundingType.PERIODIC, frequency);
    }
}
