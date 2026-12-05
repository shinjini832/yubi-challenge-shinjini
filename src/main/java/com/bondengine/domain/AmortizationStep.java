package com.bondengine.domain;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Scheduled principal repayment step for an amortizing bond.
 *
 * @param paymentDate     scheduled unadjusted amortization date
 * @param principalAmount positive principal repayment amount
 */
public record AmortizationStep(LocalDate paymentDate, BigDecimal principalAmount) {

    /**
     * Validates non-null payment date and strictly positive principal repayment.
     */
    public AmortizationStep {
        if (paymentDate == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_AMORTIZATION_SCHEDULE, "Amortization paymentDate must not be null");
        }
        if (principalAmount == null || principalAmount.signum() <= 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_AMORTIZATION_SCHEDULE,
                    "Amortization principalAmount must be > 0, got: " + principalAmount);
        }
    }
}
