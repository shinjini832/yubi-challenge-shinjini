package com.bondengine.domain;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Immutable scheduled cash flow for a single bond period.
 *
 * @param accrualStart        period accrual start date
 * @param accrualEnd          period accrual end date
 * @param paymentDate         business-day adjusted payment date
 * @param interest            coupon interest amount (non-negative)
 * @param principal           scheduled principal repayment amount (non-negative)
 * @param outstandingNotional notional outstanding during this accrual period (non-negative)
 */
public record CashFlow(
        LocalDate accrualStart,
        LocalDate accrualEnd,
        LocalDate paymentDate,
        BigDecimal interest,
        BigDecimal principal,
        BigDecimal outstandingNotional) {

    /**
     * Validates cash-flow dates and non-negative monetary components.
     */
    public CashFlow {
        if (accrualStart == null || accrualEnd == null || paymentDate == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_CASH_FLOW, "CashFlow dates must not be null");
        }
        if (accrualEnd.isBefore(accrualStart)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_CASH_FLOW,
                    "accrualEnd (" + accrualEnd + ") must not precede accrualStart (" + accrualStart + ")");
        }
        if (interest == null || interest.signum() < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_CASH_FLOW, "interest must be >= 0, got: " + interest);
        }
        if (principal == null || principal.signum() < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_CASH_FLOW, "principal must be >= 0, got: " + principal);
        }
        if (outstandingNotional == null || outstandingNotional.signum() < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_CASH_FLOW, "outstandingNotional must be >= 0, got: " + outstandingNotional);
        }
    }

    /**
     * Returns total cash flow ({@code interest + principal}).
     *
     * @return total cash flow amount
     */
    public BigDecimal totalAmount() {
        return interest.add(principal);
    }
}
