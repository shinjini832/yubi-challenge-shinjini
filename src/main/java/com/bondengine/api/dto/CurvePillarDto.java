package com.bondengine.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Market data curve pillar DTO using {@link BigDecimal} so non-finite JSON numbers are rejected.
 */
public record CurvePillarDto(
        @DecimalMin(value = "0", inclusive = false, message = "tenorYears must be > 0")
        BigDecimal tenorYears,
        LocalDate pillarDate,
        @NotNull(message = "value is required")
        BigDecimal value) {
}
