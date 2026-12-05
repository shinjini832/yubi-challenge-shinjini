package com.bondengine.api.dto;

import jakarta.validation.constraints.NotEmpty;
import java.util.List;

/**
 * Batch pricing request DTO. Item-level validation is executed per item in the controller
 * so one invalid bond never fails valid items in the batch.
 */
public record BatchPriceRequest(
        @NotEmpty(message = "items must not be empty")
        List<PriceRequest> items) {
}
