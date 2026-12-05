package com.bondengine.pricing;

import com.bondengine.common.NumericConstants;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Complete deterministic bond pricing result including prices, risk analytics, and convention audit metadata.
 */
public record PricingResult(
        String instrumentId,
        LocalDate settlementDate,
        BigDecimal faceValue,
        String currency,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal yield,
        BigDecimal macaulayDuration,
        BigDecimal modifiedDuration,
        BigDecimal convexity,
        BigDecimal dv01,
        ConventionSnapshot conventions) {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /**
     * Returns clean price normalized per 100 face value.
     *
     * @return clean price per 100 face
     */
    public BigDecimal cleanPricePer100() {
        return NumericConstants.roundOutput(
                NumericConstants.divide(cleanPrice.multiply(HUNDRED), faceValue));
    }

    /**
     * Returns dirty price normalized per 100 face value.
     *
     * @return dirty price per 100 face
     */
    public BigDecimal dirtyPricePer100() {
        return NumericConstants.roundOutput(
                NumericConstants.divide(dirtyPrice.multiply(HUNDRED), faceValue));
    }

    /**
     * Extracts a {@link RiskMeasures} view of the prices and risk sensitivities.
     *
     * @return risk measures projection
     */
    public RiskMeasures toRiskMeasures() {
        return new RiskMeasures(
                dirtyPrice,
                cleanPrice,
                accruedInterest,
                macaulayDuration,
                modifiedDuration,
                convexity,
                dv01);
    }
}
