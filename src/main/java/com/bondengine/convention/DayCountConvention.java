package com.bondengine.convention;

import java.time.LocalDate;

/**
 * Strategy interface for calculating day counts and year fractions between two dates.
 * Implementations must be stateless and thread-safe.
 */
public interface DayCountConvention {

    /**
     * Returns the enum identifier for this convention.
     *
     * @return day-count type
     */
    DayCountType type();

    /**
     * Computes the signed day count between {@code start} (inclusive) and {@code end} (exclusive).
     *
     * @param start start date
     * @param end   end date
     * @return day count (negative if {@code end.isBefore(start)})
     */
    long dayCount(LocalDate start, LocalDate end);

    /**
     * Computes the signed year fraction between {@code start} and {@code end} using optional reference period bounds.
     *
     * @param start    accrual start date
     * @param end      accrual end date
     * @param refStart reference period start date (used by {@code ACT_ACT_ICMA}; may be {@code null} otherwise)
     * @param refEnd   reference period end date (used by {@code ACT_ACT_ICMA}; may be {@code null} otherwise)
     * @return year fraction
     */
    double yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd);

    /**
     * Computes the signed year fraction without explicit reference period dates.
     *
     * @param start accrual start date
     * @param end   accrual end date
     * @return year fraction
     */
    default double yearFraction(LocalDate start, LocalDate end) {
        return yearFraction(start, end, null, null);
    }
}
