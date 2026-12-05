package com.bondengine.pricing;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.schedule.ScheduleService;
import com.bondengine.schedule.ScheduledFlow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Shared stateless helper for projecting future bond cash flows, ex-coupon adjustments,
 * accrued interest, and settlement-date validation across flat-yield and curve pricing services.
 */
public final class BondFlowSupport {

    private BondFlowSupport() {
    }

    /**
     * Validates that {@code settlementDate} falls within the bond's active life {@code [earliestDate, maturityDate)}.
     *
     * @param ts             bond term sheet
     * @param settlementDate settlement date to validate
     */
    public static void validateSettlementDate(TermSheet ts, LocalDate settlementDate) {
        if (settlementDate == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "settlementDate must not be null");
        }
        LocalDate earliest = ts.issueDate().isBefore(ts.datedDate()) ? ts.issueDate() : ts.datedDate();
        if (settlementDate.isBefore(earliest)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_DATE_RANGE,
                    "settlementDate (" + settlementDate + ") precedes earliest bond date (" + earliest + ")");
        }
        if (!settlementDate.isBefore(ts.maturityDate())) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_DATE_RANGE,
                    "settlementDate (" + settlementDate + ") must be strictly before maturityDate ("
                            + ts.maturityDate() + ")");
        }
    }

    /**
     * Extracts future cash flows after {@code settlementDate}, cumulative day-count times from settlement,
     * payment dates, and accrued interest (respecting ex-coupon windows).
     *
     * @param bond            validated bond
     * @param settlementDate  settlement date
     * @param scheduleService schedule service
     * @return projected flow bundle
     */
    public static ProjectedFlows project(Bond bond, LocalDate settlementDate, ScheduleService scheduleService) {
        TermSheet ts = bond.termSheet();
        validateSettlementDate(ts, settlementDate);

        DayCountConvention dayCount = DayCountRegistry.get(ts.dayCount());
        List<ScheduledFlow> allFlows = scheduleService.generateDetailed(bond);

        int firstFutureIdx = -1;
        for (int i = 0; i < allFlows.size(); i++) {
            if (allFlows.get(i).cashFlow().paymentDate().isAfter(settlementDate)) {
                firstFutureIdx = i;
                break;
            }
        }
        if (firstFutureIdx < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_DATE_RANGE,
                    "No future cash flows remain after settlementDate " + settlementDate);
        }

        int count = allFlows.size() - firstFutureIdx;
        double[] amounts = new double[count];
        double[] times = new double[count];
        LocalDate[] paymentDates = new LocalDate[count];

        BigDecimal accrued = BigDecimal.ZERO;
        LocalDate lastRefDate = settlementDate;
        double refCumulativeTime = 0.0;

        for (int j = 0; j < count; j++) {
            ScheduledFlow sf = allFlows.get(firstFutureIdx + j);
            CashFlow cf = sf.cashFlow();

            boolean exCoupon = false;
            if (ts.exCouponDays() > 0 && cf.interest().signum() > 0) {
                LocalDate exCouponDate = BusinessDayConvention.shiftBusinessDays(
                        cf.paymentDate(), -ts.exCouponDays(), bond.calendar());
                if (!settlementDate.isBefore(exCouponDate) && !settlementDate.isBefore(cf.accrualStart())) {
                    exCoupon = true;
                }
            }

            if (j == 0) {
                accrued = computeAccrued(ts, dayCount, sf, settlementDate, exCoupon);
            }

            if (exCoupon || cf.interest().signum() == 0) {
                amounts[j] = cf.principal().doubleValue();
            } else if (cf.principal().signum() == 0) {
                amounts[j] = cf.interest().doubleValue();
            } else {
                amounts[j] = cf.interest().add(cf.principal()).doubleValue();
            }
            paymentDates[j] = cf.paymentDate();

            // Measure from the previous unadjusted coupon boundary (QuantLib CashFlows::npv convention)
            boolean regularEnd = cf.paymentDate().equals(sf.refEnd())
                    && sf.refEnd().isAfter(lastRefDate)
                    && !sf.refEnd().isAfter(cf.accrualEnd());
            if (regularEnd) {
                double dt = dayCount.yearFraction(lastRefDate, sf.refEnd(), sf.refStart(), sf.refEnd());
                times[j] = refCumulativeTime + dt;
                refCumulativeTime += dt;
                lastRefDate = sf.refEnd();
            } else {
                double dt = dayCount.yearFraction(lastRefDate, cf.paymentDate(), sf.refStart(), sf.refEnd());
                times[j] = refCumulativeTime + dt;
                if (sf.refEnd().isAfter(lastRefDate) && !sf.refEnd().isAfter(cf.accrualEnd())) {
                    refCumulativeTime += dayCount.yearFraction(lastRefDate, sf.refEnd(), sf.refStart(), sf.refEnd());
                    lastRefDate = sf.refEnd();
                }
            }
        }

        return new ProjectedFlows(amounts, times, paymentDates, accrued);
    }

    private static BigDecimal computeAccrued(
            TermSheet ts,
            DayCountConvention dayCount,
            ScheduledFlow currentPeriod,
            LocalDate settlementDate,
            boolean exCoupon) {
        CashFlow cf = currentPeriod.cashFlow();
        if (ts.frequency() == Frequency.ZERO || ts.couponRate().signum() == 0) {
            return BigDecimal.ZERO;
        }
        if (!settlementDate.isAfter(cf.accrualStart())) {
            return BigDecimal.ZERO;
        }
        LocalDate effectiveSettle = settlementDate.isBefore(cf.accrualEnd())
                ? settlementDate
                : cf.accrualEnd();

        if (exCoupon) {
            double remainingYf = dayCount.yearFraction(
                    effectiveSettle, cf.accrualEnd(), currentPeriod.refStart(), currentPeriod.refEnd());
            return cf.outstandingNotional()
                    .multiply(ts.couponRate())
                    .multiply(BigDecimal.valueOf(remainingYf))
                    .negate();
        }

        double accruedYf = dayCount.yearFraction(
                cf.accrualStart(), effectiveSettle, currentPeriod.refStart(), currentPeriod.refEnd());
        return cf.outstandingNotional()
                .multiply(ts.couponRate())
                .multiply(BigDecimal.valueOf(accruedYf));
    }

    /**
     * Projected cash-flow arrays and accrued interest from a given settlement date.
     */
    public record ProjectedFlows(
            double[] amounts,
            double[] times,
            LocalDate[] paymentDates,
            BigDecimal accruedInterest) {
    }
}
