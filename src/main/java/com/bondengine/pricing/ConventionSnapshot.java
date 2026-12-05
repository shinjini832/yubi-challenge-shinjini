package com.bondengine.pricing;

import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;

/**
 * Audit snapshot of the exact conventions applied during a pricing or yield calculation.
 */
public record ConventionSnapshot(
        DayCountType dayCount,
        Frequency couponFrequency,
        BusinessDayConventionType businessDayConvention,
        String calendarId,
        AccrualRule accrualRule,
        CompoundingType yieldCompounding,
        Frequency yieldFrequency,
        int settlementLagDays,
        int exCouponDays) {

    /**
     * Builds a {@link ConventionSnapshot} from a {@link TermSheet} and {@link Yield}.
     *
     * @param termSheet bond term sheet
     * @param yield     yield convention used
     * @return immutable convention snapshot
     */
    public static ConventionSnapshot of(TermSheet termSheet, Yield yield) {
        return new ConventionSnapshot(
                termSheet.dayCount(),
                termSheet.frequency(),
                termSheet.businessDayConvention(),
                termSheet.calendarId(),
                termSheet.accrualRule(),
                yield.compounding(),
                yield.compoundingFrequency(),
                termSheet.settlementLagDays(),
                termSheet.exCouponDays());
    }
}
