package com.bondengine.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * Request DTO for {@code POST /api/v1/risk}.
 */
public record RiskRequest(
        @NotNull(message = "termSheet is required")
        @Valid
        TermSheetDto termSheet,
        LocalDate settlementDate,
        LocalDate tradeDate,
        @NotNull(message = "yield is required")
        @Valid
        YieldDto yield) {
}
