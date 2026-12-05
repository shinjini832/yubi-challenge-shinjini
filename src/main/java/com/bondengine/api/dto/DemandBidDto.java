package com.bondengine.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * Investor demand bid DTO using {@link BigDecimal} for price/yield/quantity.
 */
public record DemandBidDto(
        @DecimalMin(value = "0", inclusive = false, message = "price must be > 0")
        BigDecimal price,
        BigDecimal yield,
        @NotNull(message = "quantity is required")
        @DecimalMin(value = "0", inclusive = false, message = "quantity must be > 0")
        BigDecimal quantity) {
}
