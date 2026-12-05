package com.bondengine.schedule;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.NumericConstants;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.BusinessDayRegistry;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.AmortizationStep;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic, stateless generator for bond cash-flow schedules.
 * Supports backward/forward coupon generation, short/long front and back stubs,
 * zero-coupon bonds, business-day adjustments, and amortizing principal schedules.
 */
public final class ScheduleGenerator {

    private ScheduleGenerator() {
    }

    /**
     * Generates the ordered, immutable list of {@link CashFlow} entries for {@code bond}.
     *
     * @param bond bond pairing a validated {@link TermSheet} and {@link HolidayCalendar}
     * @return immutable cash-flow schedule ordered by strictly increasing payment dates
     */
    public static List<CashFlow> generate(Bond bond) {
        return generateDetailed(bond).stream()
                .map(ScheduledFlow::cashFlow)
                .toList();
    }

    /**
     * Generates the ordered, immutable list of {@link ScheduledFlow} entries (including reference periods)
     * for {@code bond}.
     *
     * @param bond bond pairing a validated {@link TermSheet} and {@link HolidayCalendar}
     * @return immutable detailed cash-flow schedule
     */
    public static List<ScheduledFlow> generateDetailed(Bond bond) {
        Objects.requireNonNull(bond, "bond must not be null");
        TermSheet ts = bond.termSheet();
        HolidayCalendar calendar = bond.calendar();

        DayCountConvention dayCount = DayCountRegistry.get(ts.dayCount());
        BusinessDayConvention bdc = BusinessDayRegistry.get(ts.businessDayConvention());

        List<PeriodSpec> periods = buildCouponPeriods(ts);
        List<AmortizationStep> amortSteps = ts.amortizationSchedule();
        boolean amortizing = !amortSteps.isEmpty();

        List<ScheduledFlow> scheduledFlows = new ArrayList<>(periods.size() + amortSteps.size());
        BigDecimal outstanding = ts.faceValue();
        int amortIndex = 0;
        LocalDate prevPaymentDate = null;

        for (int i = 0; i < periods.size(); i++) {
            PeriodSpec period = periods.get(i);

            if (!amortizing) {
                BigDecimal principal = (i == periods.size() - 1)
                        ? outstanding
                        : BigDecimal.ZERO.setScale(NumericConstants.INTERNAL_SCALE, NumericConstants.ROUNDING_MODE);

                LocalDate paymentDate = bdc.adjust(period.end(), calendar);
                validateStrictlyIncreasingPayment(prevPaymentDate, paymentDate);

                LocalDate accrualStart = resolveAccrualStart(i == 0, period.start(), prevPaymentDate, ts.accrualRule());
                LocalDate accrualEnd = resolveAccrualEnd(period.end(), paymentDate, ts.accrualRule());
                LocalDate refStart = resolveRefDate(period.refStart(), bdc, calendar, ts.accrualRule());
                LocalDate refEnd = resolveRefDate(period.refEnd(), bdc, calendar, ts.accrualRule());

                BigDecimal interest = computeInterest(
                        ts, outstanding, dayCount, accrualStart, accrualEnd, refStart, refEnd);

                CashFlow cf = new CashFlow(accrualStart, accrualEnd, paymentDate, interest, principal, outstanding);
                scheduledFlows.add(new ScheduledFlow(cf, refStart, refEnd));
                prevPaymentDate = paymentDate;
                continue;
            }

            // Amortizing bond: split the coupon period at any intermediate amortization date.
            LocalDate subStart = period.start();
            while (amortIndex < amortSteps.size()
                    && !amortSteps.get(amortIndex).paymentDate().isAfter(period.end())) {
                AmortizationStep step = amortSteps.get(amortIndex);
                LocalDate subEnd = step.paymentDate();
                BigDecimal principal = step.principalAmount();

                LocalDate paymentDate = bdc.adjust(subEnd, calendar);
                validateStrictlyIncreasingPayment(prevPaymentDate, paymentDate);

                boolean isVeryFirst = scheduledFlows.isEmpty();
                LocalDate accrualStart = resolveAccrualStart(isVeryFirst, subStart, prevPaymentDate, ts.accrualRule());
                LocalDate accrualEnd = resolveAccrualEnd(subEnd, paymentDate, ts.accrualRule());
                LocalDate refStart = resolveRefDate(period.refStart(), bdc, calendar, ts.accrualRule());
                LocalDate refEnd = resolveRefDate(period.refEnd(), bdc, calendar, ts.accrualRule());

                BigDecimal interest = computeInterest(
                        ts, outstanding, dayCount, accrualStart, accrualEnd, refStart, refEnd);

                CashFlow cf = new CashFlow(accrualStart, accrualEnd, paymentDate, interest, principal, outstanding);
                scheduledFlows.add(new ScheduledFlow(cf, refStart, refEnd));
                outstanding = outstanding.subtract(principal);
                prevPaymentDate = paymentDate;
                subStart = subEnd;
                amortIndex++;
            }

            // Emit remaining coupon tail if the last amortization inside this period preceded period.end()
            if (subStart.isBefore(period.end())) {
                LocalDate paymentDate = bdc.adjust(period.end(), calendar);
                validateStrictlyIncreasingPayment(prevPaymentDate, paymentDate);

                boolean isVeryFirst = scheduledFlows.isEmpty();
                LocalDate accrualStart = resolveAccrualStart(isVeryFirst, subStart, prevPaymentDate, ts.accrualRule());
                LocalDate accrualEnd = resolveAccrualEnd(period.end(), paymentDate, ts.accrualRule());
                LocalDate refStart = resolveRefDate(period.refStart(), bdc, calendar, ts.accrualRule());
                LocalDate refEnd = resolveRefDate(period.refEnd(), bdc, calendar, ts.accrualRule());

                BigDecimal interest = computeInterest(
                        ts, outstanding, dayCount, accrualStart, accrualEnd, refStart, refEnd);

                BigDecimal zeroPrincipal =
                        BigDecimal.ZERO.setScale(NumericConstants.INTERNAL_SCALE, NumericConstants.ROUNDING_MODE);
                CashFlow cf = new CashFlow(
                        accrualStart, accrualEnd, paymentDate, interest, zeroPrincipal, outstanding);
                scheduledFlows.add(new ScheduledFlow(cf, refStart, refEnd));
                prevPaymentDate = paymentDate;
            }
        }

        return List.copyOf(scheduledFlows);
    }

    private static BigDecimal computeInterest(
            TermSheet ts,
            BigDecimal outstanding,
            DayCountConvention dayCount,
            LocalDate accrualStart,
            LocalDate accrualEnd,
            LocalDate refStart,
            LocalDate refEnd) {
        if (ts.frequency() == Frequency.ZERO || ts.couponRate().signum() == 0) {
            return BigDecimal.ZERO.setScale(NumericConstants.INTERNAL_SCALE, NumericConstants.ROUNDING_MODE);
        }
        double yf = dayCount.yearFraction(accrualStart, accrualEnd, refStart, refEnd);
        BigDecimal raw = outstanding
                .multiply(ts.couponRate())
                .multiply(BigDecimal.valueOf(yf));
        return NumericConstants.roundInternal(raw);
    }

    private static LocalDate resolveAccrualStart(
            boolean isFirstFlow, LocalDate unadjustedStart, LocalDate prevPaymentDate, AccrualRule rule) {
        if (isFirstFlow || rule == AccrualRule.UNADJUSTED) {
            return unadjustedStart;
        }
        return prevPaymentDate;
    }

    private static LocalDate resolveAccrualEnd(
            LocalDate unadjustedEnd, LocalDate paymentDate, AccrualRule rule) {
        return rule == AccrualRule.ADJUSTED ? paymentDate : unadjustedEnd;
    }

    private static LocalDate resolveRefDate(
            LocalDate unadjustedRef, BusinessDayConvention bdc, HolidayCalendar calendar, AccrualRule rule) {
        return rule == AccrualRule.ADJUSTED ? bdc.adjust(unadjustedRef, calendar) : unadjustedRef;
    }

    private static void validateStrictlyIncreasingPayment(LocalDate prev, LocalDate current) {
        if (prev != null && !current.isAfter(prev)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_STUB_DATES,
                    "Adjusted payment dates must be strictly increasing: " + prev + " followed by " + current);
        }
    }

    private static List<PeriodSpec> buildCouponPeriods(TermSheet ts) {
        LocalDate dated = ts.datedDate();
        LocalDate maturity = ts.maturityDate();

        if (ts.frequency() == Frequency.ZERO) {
            LocalDate refStart = stepMonths(maturity, -12, isEndOfMonth(maturity));
            return List.of(new PeriodSpec(dated, maturity, refStart, maturity));
        }

        int months = ts.frequency().monthsPerPeriod();
        LocalDate firstCpn = ts.firstCouponDate();
        LocalDate penultCpn = ts.penultimateCouponDate();
        boolean eom = resolveEndOfMonth(dated, maturity, firstCpn, penultCpn);

        List<LocalDate> dates;
        if (firstCpn == null && penultCpn == null) {
            dates = generateBackward(dated, maturity, months, eom);
        } else if (firstCpn != null && penultCpn == null) {
            dates = generateForwardFromFirst(dated, firstCpn, maturity, months, eom);
        } else {
            dates = generateWithPenultimate(dated, firstCpn, penultCpn, maturity, months, eom);
        }

        List<PeriodSpec> periods = new ArrayList<>(dates.size() - 1);
        int lastIdx = dates.size() - 1;
        for (int i = 0; i < lastIdx; i++) {
            LocalDate pStart = dates.get(i);
            LocalDate pEnd = dates.get(i + 1);
            LocalDate refStart = pStart;
            LocalDate refEnd = pEnd;

            if (i == 0) {
                LocalDate notionalStart = stepMonths(pEnd, -months, eom);
                if (!pStart.equals(notionalStart)) {
                    refStart = notionalStart;
                }
            } else if (i == lastIdx - 1) {
                LocalDate notionalEnd = stepMonths(pStart, months, eom);
                if (!pEnd.equals(notionalEnd)) {
                    refEnd = notionalEnd;
                }
            }
            periods.add(new PeriodSpec(pStart, pEnd, refStart, refEnd));
        }
        return periods;
    }

    private static List<LocalDate> generateBackward(
            LocalDate dated, LocalDate maturity, int months, boolean eom) {
        List<LocalDate> reversed = new ArrayList<>();
        reversed.add(maturity);
        for (int k = 1; ; k++) {
            LocalDate candidate = stepMonths(maturity, -((long) k * months), eom);
            if (!candidate.isAfter(dated)) {
                break;
            }
            reversed.add(candidate);
        }
        reversed.add(dated);
        Collections.reverse(reversed);
        return reversed;
    }

    private static List<LocalDate> generateForwardFromFirst(
            LocalDate dated, LocalDate firstCoupon, LocalDate maturity, int months, boolean eom) {
        List<LocalDate> dates = new ArrayList<>();
        dates.add(dated);
        dates.add(firstCoupon);
        if (!firstCoupon.equals(maturity)) {
            for (int k = 1; ; k++) {
                LocalDate candidate = stepMonths(firstCoupon, (long) k * months, eom);
                if (!candidate.isBefore(maturity)) {
                    break;
                }
                dates.add(candidate);
            }
            dates.add(maturity);
        }
        return dates;
    }

    private static List<LocalDate> generateWithPenultimate(
            LocalDate dated,
            LocalDate firstCoupon,
            LocalDate penultimate,
            LocalDate maturity,
            int months,
            boolean eom) {
        LocalDate lowerBound = firstCoupon != null ? firstCoupon : dated;
        List<LocalDate> reversed = new ArrayList<>();
        reversed.add(maturity);
        reversed.add(penultimate);
        if (!penultimate.equals(lowerBound)) {
            for (int k = 1; ; k++) {
                LocalDate candidate = stepMonths(penultimate, -((long) k * months), eom);
                if (!candidate.isAfter(lowerBound)) {
                    break;
                }
                reversed.add(candidate);
            }
            reversed.add(lowerBound);
        }
        if (firstCoupon != null && !dated.equals(firstCoupon)) {
            reversed.add(dated);
        }
        Collections.reverse(reversed);
        return reversed;
    }

    private static boolean resolveEndOfMonth(
            LocalDate dated, LocalDate maturity, LocalDate firstCoupon, LocalDate penultimate) {
        LocalDate primaryAnchor = (firstCoupon != null && penultimate == null) ? firstCoupon : maturity;
        if (!isEndOfMonth(primaryAnchor)) {
            return false;
        }
        return isEndOfMonth(dated)
                || (firstCoupon != null && isEndOfMonth(firstCoupon))
                || (penultimate != null && isEndOfMonth(penultimate));
    }

    private static boolean isEndOfMonth(LocalDate date) {
        return date.getDayOfMonth() == date.lengthOfMonth();
    }

    private static LocalDate stepMonths(LocalDate anchor, long signedMonths, boolean eom) {
        LocalDate shifted = anchor.plusMonths(signedMonths);
        return eom ? YearMonth.from(shifted).atEndOfMonth() : shifted;
    }

    private record PeriodSpec(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd) {
    }
}
