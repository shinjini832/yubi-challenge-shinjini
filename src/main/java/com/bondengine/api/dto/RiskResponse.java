package com.bondengine.api.dto;

import com.bondengine.pricing.ConventionSnapshot;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Response DTO for {@code POST /api/v1/risk}.
 */
public record RiskResponse(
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
        BigDecimal priceYieldElasticity,
        ConventionSnapshot conventions) {
}
