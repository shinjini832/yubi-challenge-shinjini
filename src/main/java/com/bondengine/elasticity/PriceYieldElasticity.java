package com.bondengine.elasticity;

import java.math.BigDecimal;

/**
 * Analytic price-yield elasticity {@code E = (dP/P)/(dy/y) = -ModifiedDuration * y}.
 *
 * @param elasticity       dimensionless price-yield elasticity
 * @param modifiedDuration modified duration used
 * @param yieldRate        annualized decimal yield
 */
public record PriceYieldElasticity(
        BigDecimal elasticity,
        BigDecimal modifiedDuration,
        BigDecimal yieldRate) {
}
