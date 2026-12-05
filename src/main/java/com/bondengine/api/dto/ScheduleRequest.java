package com.bondengine.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * Request DTO for {@code POST /api/v1/schedule}.
 */
public record ScheduleRequest(
        @NotNull(message = "termSheet is required")
        @Valid
        TermSheetDto termSheet) {
}
