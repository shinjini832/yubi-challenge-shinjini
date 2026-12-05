package com.bondengine.api.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/schedule}.
 */
public record ScheduleResponse(
        String instrumentId,
        BigDecimal faceValue,
        String currency,
        int cashFlowCount,
        List<CashFlowDto> cashFlows) {
}
