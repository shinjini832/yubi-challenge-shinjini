package com.bondengine.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Serialized cash-flow row DTO.
 */
public record CashFlowDto(
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate paymentDate,
        BigDecimal interest,
        BigDecimal principal,
        BigDecimal totalAmount,
        BigDecimal outstandingNotional) {
}
