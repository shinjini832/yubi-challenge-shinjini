package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Response DTO for {@code POST /api/v1/yield}.
 */
public record YieldResponse(
        String instrumentId,
        LocalDate settlementDate,
        BigDecimal cleanPrice,
        BigDecimal accruedInterest,
        BigDecimal dirtyPrice,
        BigDecimal yield,
        CompoundingType compounding,
        Frequency compoundingFrequency) {
}
