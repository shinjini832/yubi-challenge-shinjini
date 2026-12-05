package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

/**
 * Yield specification DTO.
 */
public record YieldDto(
        @NotNull(message = "rate is required")
        BigDecimal rate,
        CompoundingType compounding,
        Frequency compoundingFrequency) {
}
