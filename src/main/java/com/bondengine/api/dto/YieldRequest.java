package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO for {@code POST /api/v1/yield}.
 */
public record YieldRequest(
        @NotNull(message = "termSheet is required")
        @Valid
        TermSheetDto termSheet,
        LocalDate settlementDate,
        LocalDate tradeDate,
        @NotNull(message = "cleanPrice is required")
        BigDecimal cleanPrice,
        CompoundingType compounding,
        Frequency yieldFrequency) {
}
