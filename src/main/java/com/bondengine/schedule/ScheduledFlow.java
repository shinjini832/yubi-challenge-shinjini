package com.bondengine.schedule;

import com.bondengine.domain.CashFlow;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Internal/cross-module pairing of a generated {@link CashFlow} with its notional coupon reference period
 * ({@code refStart}, {@code refEnd}) needed by {@code ACT_ACT_ICMA} pricing and accrued interest.
 *
 * @param cashFlow generated cash flow
 * @param refStart reference period start date
 * @param refEnd   reference period end date
 */
public record ScheduledFlow(CashFlow cashFlow, LocalDate refStart, LocalDate refEnd) {

    /**
     * Validates non-null components.
     */
    public ScheduledFlow {
        Objects.requireNonNull(cashFlow, "cashFlow must not be null");
        Objects.requireNonNull(refStart, "refStart must not be null");
        Objects.requireNonNull(refEnd, "refEnd must not be null");
    }
}
