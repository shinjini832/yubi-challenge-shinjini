package com.bondengine.api.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Request DTO representing one scheduled principal repayment step.
 */
public record AmortizationStepDto(
        @NotNull(message = "paymentDate is required")
        LocalDate paymentDate,
        @NotNull(message = "principalAmount is required")
        @DecimalMin(value = "0", inclusive = false, message = "principalAmount must be > 0")
        BigDecimal principalAmount) {
}
