package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO for {@code POST /api/v1/curve/zspread}.
 */
public record ZSpreadRequest(
        @NotNull(message = "termSheet is required")
        @Valid
        TermSheetDto termSheet,
        LocalDate settlementDate,
        LocalDate tradeDate,
        @NotNull(message = "curve is required")
        @Valid
        MarketDataDto curve,
        @NotNull(message = "cleanPrice is required")
        BigDecimal cleanPrice,
        CompoundingType spreadCompounding,
        Frequency spreadFrequency) {
}
