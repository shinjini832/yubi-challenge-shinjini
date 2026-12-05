package com.bondengine.pricing;

import java.math.BigDecimal;

/**
 * Immutable bundle of bond price and analytic interest-rate risk measures.
 *
 * @param dirtyPrice       dirty (invoice) price in face-value currency units
 * @param cleanPrice       clean (flat) price in face-value currency units
 * @param accruedInterest  accrued coupon interest in face-value currency units
 * @param macaulayDuration Macaulay duration in years
 * @param modifiedDuration modified duration in years
 * @param convexity        analytic convexity
 * @param dv01             dollar value of 1 basis point ({@code 0.0001}) yield shift
 */
public record RiskMeasures(
        BigDecimal dirtyPrice,
        BigDecimal cleanPrice,
        BigDecimal accruedInterest,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal convexity,
        BigDecimal dv01) {
}
