package com.bondengine.curve;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.calendar.WeekendOnlyCalendar;
import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.schedule.ScheduleGenerator;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Bootstraps a {@link ZeroCurve} from a maturity-ordered sequence of par instruments
 * (zero-coupon deposits and fixed-coupon par bonds/swaps).
 */
public final class CurveBootstrapper {

    private CurveBootstrapper() {
    }

    /**
     * Bootstraps a continuous-compounded zero curve using weekend-only calendar and modified-following convention.
     */
    public static ZeroCurve bootstrap(
            LocalDate valuationDate,
            List<ParInstrument> instruments,
            DayCountType curveDayCount,
            InterpolationType interpolation,
            ExtrapolationPolicy extrapolation) {
        return bootstrap(
                valuationDate,
                instruments,
                WeekendOnlyCalendar.INSTANCE,
                BusinessDayConventionType.MODIFIED_FOLLOWING,
                curveDayCount,
                CompoundingType.CONTINUOUS,
                Frequency.ANNUAL,
                interpolation,
                extrapolation,
                true);
    }

    /**
     * Bootstraps a {@link ZeroCurve} from {@code instruments}.
     *
     * @param valuationDate        curve valuation date
     * @param instruments          maturity-sorted par instruments
     * @param calendar             holiday calendar for par schedule adjustment
     * @param bdc                  business-day convention for par schedules
     * @param curveDayCount        day-count convention for curve tenors
     * @param curveCompounding     target curve zero-rate compounding convention
     * @param curveFrequency       target curve compounding frequency
     * @param interpolation        interpolation strategy
     * @param extrapolation        extrapolation policy
     * @param rejectNonMonotonicDf whether increasing discount factors should be rejected
     * @return bootstrapped {@link ZeroCurve}
     */
    public static ZeroCurve bootstrap(
            LocalDate valuationDate,
            List<ParInstrument> instruments,
            HolidayCalendar calendar,
            BusinessDayConventionType bdc,
            DayCountType curveDayCount,
            CompoundingType curveCompounding,
            Frequency curveFrequency,
            InterpolationType interpolation,
            ExtrapolationPolicy extrapolation,
            boolean rejectNonMonotonicDf) {
        Objects.requireNonNull(valuationDate, "valuationDate must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        Objects.requireNonNull(bdc, "bdc must not be null");
        Objects.requireNonNull(curveDayCount, "curveDayCount must not be null");
        Objects.requireNonNull(curveCompounding, "curveCompounding must not be null");
        Objects.requireNonNull(curveFrequency, "curveFrequency must not be null");
        Objects.requireNonNull(interpolation, "interpolation must not be null");
        Objects.requireNonNull(extrapolation, "extrapolation must not be null");

        if (instruments == null || instruments.isEmpty()) {
            throw new InvalidMarketDataException("Par instruments list must not be empty");
        }

        DayCountConvention curveDc = DayCountRegistry.get(curveDayCount);
        List<CurvePillar> pillars = new ArrayList<>(instruments.size());
        List<List<CashFlow>> instrumentFlows = new ArrayList<>(instruments.size());
        ZeroCurve currentCurve = null;
        double prevTenor = 0.0;

        for (ParInstrument inst : instruments) {
            if (inst == null) {
                throw new InvalidMarketDataException("ParInstrument must not be null");
            }
            if (!inst.maturityDate().isAfter(valuationDate)) {
                throw new InvalidMarketDataException(
                        "ParInstrument maturity (" + inst.maturityDate()
                                + ") must be strictly after valuationDate (" + valuationDate + ")");
            }

            TermSheet parSheet = TermSheet.builder()
                    .instrumentId("PAR-" + inst.maturityDate())
                    .faceValue(BigDecimal.ONE)
                    .currency("USD")
                    .couponRate(inst.frequency() == Frequency.ZERO ? BigDecimal.ZERO : inst.parRate())
                    .issueDate(valuationDate)
                    .maturityDate(inst.maturityDate())
                    .frequency(inst.frequency())
                    .dayCount(inst.dayCount())
                    .businessDayConvention(bdc)
                    .calendarId(calendar.id())
                    .accrualRule(AccrualRule.UNADJUSTED)
                    .build();

            List<CashFlow> flows = ScheduleGenerator.generate(new Bond(parSheet, calendar));
            instrumentFlows.add(flows);
            CashFlow finalFlow = flows.get(flows.size() - 1);
            double finalTenor = curveDc.yearFraction(valuationDate, finalFlow.paymentDate());
            if (finalTenor <= prevTenor) {
                throw new InvalidMarketDataException(
                        "Par instruments must produce strictly increasing tenors: "
                                + prevTenor + " then " + finalTenor);
            }

            double solvedDf;
            if (inst.frequency() == Frequency.ZERO) {
                double instYf = DayCountRegistry.get(inst.dayCount())
                        .yearFraction(valuationDate, finalFlow.paymentDate());
                double denom = 1.0 + inst.parRate().doubleValue() * instYf;
                if (denom <= 0.0) {
                    throw new InvalidMarketDataException("Invalid deposit par rate: " + inst.parRate());
                }
                solvedDf = 1.0 / denom;
            } else if (currentCurve != null && allIntermediateCovered(flows, curveDc, valuationDate, prevTenor)) {
                double knownPv = 0.0;
                for (int i = 0; i < flows.size() - 1; i++) {
                    CashFlow cf = flows.get(i);
                    double t = curveDc.yearFraction(valuationDate, cf.paymentDate());
                    knownPv += cf.totalAmount().doubleValue() * currentCurve.discountFactor(t);
                }
                double finalAmount = finalFlow.totalAmount().doubleValue();
                solvedDf = (1.0 - knownPv) / finalAmount;
            } else {
                solvedDf = solveBootstrapDf(
                        valuationDate,
                        flows,
                        finalTenor,
                        pillars,
                        curveDc,
                        curveDayCount,
                        curveCompounding,
                        curveFrequency,
                        interpolation);
            }

            if (!Double.isFinite(solvedDf) || solvedDf <= 0.0) {
                throw new InvalidMarketDataException(
                        "Bootstrapping produced non-positive discount factor at "
                                + inst.maturityDate() + ": " + solvedDf);
            }

            pillars.add(CurvePillar.ofTenor(finalTenor, solvedDf));
            currentCurve = buildCurve(
                    valuationDate,
                    pillars,
                    curveDayCount,
                    curveCompounding,
                    curveFrequency,
                    interpolation,
                    extrapolation,
                    rejectNonMonotonicDf);
            prevTenor = finalTenor;
        }

        // Non-local splines (e.g. monotone cubic) couple earlier segment tangents to later pillars;
        // run fixed-point refinement so all par instruments reprice accurately.
        if (interpolation == InterpolationType.MONOTONE_CUBIC_ZERO && pillars.size() > 2) {
            for (int pass = 0; pass < 8; pass++) {
                double maxDelta = 0.0;
                for (int k = 0; k < instruments.size(); k++) {
                    ParInstrument inst = instruments.get(k);
                    if (inst.frequency() == Frequency.ZERO) {
                        continue;
                    }
                    List<CashFlow> flows = instrumentFlows.get(k);
                    CashFlow finalFlow = flows.get(flows.size() - 1);
                    double knownPv = 0.0;
                    for (int i = 0; i < flows.size() - 1; i++) {
                        CashFlow cf = flows.get(i);
                        double t = curveDc.yearFraction(valuationDate, cf.paymentDate());
                        knownPv += cf.totalAmount().doubleValue() * currentCurve.discountFactor(t);
                    }
                    double newDf = (1.0 - knownPv) / finalFlow.totalAmount().doubleValue();
                    double oldDf = pillars.get(k).value();
                    maxDelta = Math.max(maxDelta, Math.abs(newDf - oldDf));
                    pillars.set(k, CurvePillar.ofTenor(pillars.get(k).tenorYears(), newDf));
                    currentCurve = buildCurve(
                            valuationDate,
                            pillars,
                            curveDayCount,
                            curveCompounding,
                            curveFrequency,
                            interpolation,
                            extrapolation,
                            rejectNonMonotonicDf);
                }
                if (maxDelta < 1e-13) {
                    break;
                }
            }
        }

        return currentCurve;
    }

    private static boolean allIntermediateCovered(
            List<CashFlow> flows, DayCountConvention curveDc, LocalDate valuationDate, double maxTenor) {
        for (int i = 0; i < flows.size() - 1; i++) {
            double t = curveDc.yearFraction(valuationDate, flows.get(i).paymentDate());
            if (t > maxTenor + 1e-12) {
                return false;
            }
        }
        return true;
    }

    private static double solveBootstrapDf(
            LocalDate valuationDate,
            List<CashFlow> flows,
            double finalTenor,
            List<CurvePillar> existingPillars,
            DayCountConvention curveDc,
            DayCountType curveDayCount,
            CompoundingType curveCompounding,
            Frequency curveFrequency,
            InterpolationType interpolation) {
        double lo = 1e-8;
        double hi = 1.5;
        for (int iter = 0; iter < 80; iter++) {
            double mid = 0.5 * (lo + hi);
            List<CurvePillar> candidate = new ArrayList<>(existingPillars.size() + 1);
            candidate.addAll(existingPillars);
            candidate.add(CurvePillar.ofTenor(finalTenor, mid));
            ZeroCurve curve = buildCurve(
                    valuationDate,
                    candidate,
                    curveDayCount,
                    curveCompounding,
                    curveFrequency,
                    interpolation,
                    ExtrapolationPolicy.FLAT,
                    false);
            double pv = 0.0;
            for (CashFlow cf : flows) {
                double t = curveDc.yearFraction(valuationDate, cf.paymentDate());
                pv += cf.totalAmount().doubleValue() * curve.discountFactor(t);
            }
            if (Math.abs(pv - 1.0) <= 1e-13 || (hi - lo) <= 1e-13) {
                return mid;
            }
            if (pv < 1.0) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return 0.5 * (lo + hi);
    }

    private static ZeroCurve buildCurve(
            LocalDate valuationDate,
            List<CurvePillar> pillars,
            DayCountType curveDayCount,
            CompoundingType curveCompounding,
            Frequency curveFrequency,
            InterpolationType interpolation,
            ExtrapolationPolicy extrapolation,
            boolean rejectNonMonotonicDf) {
        MarketData md = MarketData.builder()
                .valuationDate(valuationDate)
                .dayCount(curveDayCount)
                .quoteType(CurveQuoteType.DISCOUNT_FACTOR)
                .compounding(curveCompounding)
                .compoundingFrequency(curveFrequency)
                .interpolation(interpolation)
                .extrapolation(extrapolation)
                .rejectNonMonotonicDf(rejectNonMonotonicDf)
                .pillars(pillars)
                .build();
        return ZeroCurve.fromMarketData(md);
    }
}
