package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/curve/zspread}.
 */
public record ZSpreadResponse(
        String instrumentId,
        LocalDate valuationDate,
        LocalDate settlementDate,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal zSpread,
        CompoundingType spreadCompounding,
        Frequency spreadFrequency,
        List<String> curveWarnings) {
}
