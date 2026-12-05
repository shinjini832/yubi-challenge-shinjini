package com.bondengine.convention;

/**
 * Coupon payment frequency conventions.
 */
public enum Frequency {
    ANNUAL(1, 12),
    SEMI_ANNUAL(2, 6),
    QUARTERLY(4, 3),
    MONTHLY(12, 1),
    ZERO(0, 0);

    private final int periodsPerYear;
    private final int monthsPerPeriod;

    Frequency(int periodsPerYear, int monthsPerPeriod) {
        this.periodsPerYear = periodsPerYear;
        this.monthsPerPeriod = monthsPerPeriod;
    }

    /**
     * Returns the number of coupon periods per year ({@code 0} for zero-coupon bonds).
     *
     * @return periods per year
     */
    public int periodsPerYear() {
        return periodsPerYear;
    }

    /**
     * Returns the length of one regular coupon period in months ({@code 0} for zero-coupon bonds).
     *
     * @return months per period
     */
    public int monthsPerPeriod() {
        return monthsPerPeriod;
    }

    /**
     * Returns whether this frequency represents a zero-coupon structure.
     *
     * @return true if {@link #ZERO}
     */
    public boolean isZeroCoupon() {
        return this == ZERO;
    }
}
