package com.bondengine.elasticity;

import java.math.BigDecimal;
import java.util.List;

/**
 * Result of fitting a constant-elasticity demand model {@code ln(Q) = a + e * ln(P)} by OLS.
 */
public record DemandElasticityResult(
        BigDecimal elasticity,
        BigDecimal intercept,
        BigDecimal standardError,
        BigDecimal confidenceIntervalLower,
        BigDecimal confidenceIntervalUpper,
        BigDecimal rSquared,
        int sampleCount,
        boolean reliable,
        String unreliableReason,
        List<ArcElasticityPoint> arcElasticities,
        BigDecimal revenueMaximizingPrice,
        String revenueMaximizingNote) {
}
