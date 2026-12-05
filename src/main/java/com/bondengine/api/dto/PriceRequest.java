package com.bondengine.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;

/**
 * Request DTO for {@code POST /api/v1/price}. Provide either {@code yield} or {@code curve},
 * and either {@code settlementDate} or {@code tradeDate}.
 */
public record PriceRequest(
        @NotNull(message = "termSheet is required")
        @Valid
        TermSheetDto termSheet,
        LocalDate settlementDate,
        LocalDate tradeDate,
        @Valid
        YieldDto yield,
        @Valid
        MarketDataDto curve,
        Boolean includeSchedule) {
}
