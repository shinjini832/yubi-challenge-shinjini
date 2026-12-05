package com.bondengine.api.dto;

import com.bondengine.pricing.ConventionSnapshot;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/price} supporting both flat-yield and curve pricing.
 */
public record PriceResponse(
        String instrumentId,
        String pricingMode,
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
        ConventionSnapshot conventions,
        List<String> curveWarnings,
        List<CashFlowDto> schedule) {
}
