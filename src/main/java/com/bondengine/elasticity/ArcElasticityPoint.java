package com.bondengine.elasticity;

import java.math.BigDecimal;

/**
 * Midpoint arc elasticity computed between two price-adjacent bid observations.
 *
 * @param priceLow       lower price
 * @param priceHigh      higher price
 * @param quantityLow    quantity at {@code priceLow}
 * @param quantityHigh   quantity at {@code priceHigh}
 * @param arcElasticity  midpoint arc elasticity {@code ((Q2-Q1)/Q_mid) / ((P2-P1)/P_mid)}
 */
public record ArcElasticityPoint(
        BigDecimal priceLow,
        BigDecimal priceHigh,
        BigDecimal quantityLow,
        BigDecimal quantityHigh,
        BigDecimal arcElasticity) {
}
