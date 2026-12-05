package com.bondengine.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Request DTO for {@code POST /api/v1/elasticity/demand}.
 */
public record DemandElasticityRequest(
        @Valid
        TermSheetDto termSheet,
        LocalDate settlementDate,
        @NotEmpty(message = "bids must not be empty")
        @Valid
        List<@Valid DemandBidDto> bids,
        @DecimalMin(value = "0", inclusive = false, message = "targetQuantity must be > 0")
        BigDecimal targetQuantity,
        @Min(value = 3, message = "minObservations must be >= 3")
        Integer minObservations,
        @DecimalMin(value = "0", message = "minRSquared must be >= 0")
        @DecimalMax(value = "1", message = "minRSquared must be <= 1")
        BigDecimal minRSquared,
        Boolean requireNegativeSlope) {
}
