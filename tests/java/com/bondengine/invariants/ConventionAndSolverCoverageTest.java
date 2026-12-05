package com.bondengine.invariants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.calendar.ConfigurableHolidayCalendar;
import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.calendar.WeekendOnlyCalendar;
import com.bondengine.common.CalendarLoadException;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.BusinessDayRegistry;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.pricing.YieldSolver;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConventionAndSolverCoverageTest {

    @Test
    void coversRegistryAndConventionErrorGuards() {
        assertThatThrownBy(() -> DayCountRegistry.get(null)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> BusinessDayRegistry.get(null)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> CompoundingConvention.forType(null)).isInstanceOf(InvalidTermSheetException.class);

        DayCountConvention icma = DayCountRegistry.get(DayCountType.ACT_ACT_ICMA);
        // Short ref period (< 15 days -> months == 0 fallback) and invalid ref period
        assertThat(icma.yearFraction(
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2025, 7, 1),
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2025, 1, 5))).isGreaterThan(0.0);
        assertThatThrownBy(() -> icma.yearFraction(
                LocalDate.of(2025, 1, 1),
                LocalDate.of(2025, 7, 1),
                LocalDate.of(2025, 7, 1),
                LocalDate.of(2025, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);

        for (CompoundingType t : CompoundingType.values()) {
            CompoundingConvention conv = CompoundingConvention.forType(t);
            assertThatThrownBy(() -> conv.discountFactor(0.05, -0.1, 2))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        CompoundingConvention periodic = CompoundingConvention.forType(CompoundingType.PERIODIC);
        assertThatThrownBy(() -> periodic.discountFactor(-2.5, 1.0, 2)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> periodic.discountFactorDerivative(-2.5, 1.0, 2)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> periodic.discountFactorSecondDerivative(-2.5, 1.0, 2)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> periodic.discountFactor(0.05, 1.0, 0)).isInstanceOf(IllegalArgumentException.class);

        CompoundingConvention simple = CompoundingConvention.forType(CompoundingType.SIMPLE);
        assertThatThrownBy(() -> simple.discountFactor(-1.0, 2.0, 1)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> simple.discountFactorDerivative(-1.0, 2.0, 1)).isInstanceOf(InvalidTermSheetException.class);
        assertThatThrownBy(() -> simple.discountFactorSecondDerivative(-1.0, 2.0, 1)).isInstanceOf(InvalidTermSheetException.class);

        // Zero business-day shift and degenerate all-weekend calendar
        LocalDate d = LocalDate.of(2025, 1, 15);
        assertThat(BusinessDayConvention.shiftBusinessDays(d, 0, WeekendOnlyCalendar.INSTANCE)).isEqualTo(d);

        HolidayCalendar allWeekends = new ConfigurableHolidayCalendar(
                "ALL_WEEKEND", EnumSet.allOf(DayOfWeek.class), Set.of());
        assertThatThrownBy(() -> BusinessDayConvention.nextBusinessDay(d, allWeekends))
                .isInstanceOf(CalendarLoadException.class);
        assertThatThrownBy(() -> BusinessDayConvention.previousBusinessDay(d, allWeekends))
                .isInstanceOf(CalendarLoadException.class);
        assertThatThrownBy(() -> BusinessDayConvention.shiftBusinessDays(d, 1, allWeekends))
                .isInstanceOf(CalendarLoadException.class);
    }

    @Test
    void coversPricingResultHelpersAndSimpleAndContinuousYieldSolverPaths() {
        PricingService pricingService = new PricingService(new ScheduleService());
        TermSheet ts = TermSheet.builder()
                .instrumentId("COV-BOND")
                .faceValue(new BigDecimal("1000.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.06"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2027, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConvention.class == null ? null : com.bondengine.convention.BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        LocalDate settle = LocalDate.of(2025, 4, 10);
        PricingResult simpleRes = pricingService.price(
                Bond.of(ts), settle, new Yield(new BigDecimal("0.05"), CompoundingType.SIMPLE, Frequency.ANNUAL));
        assertThat(simpleRes.cleanPricePer100().doubleValue())
                .isCloseTo(simpleRes.cleanPrice().doubleValue() / 10.0, within(1e-7));
        assertThat(simpleRes.dirtyPricePer100().doubleValue())
                .isCloseTo(simpleRes.dirtyPrice().doubleValue() / 10.0, within(1e-7));

        Yield simpleSolved = pricingService.yield(
                Bond.of(ts), settle, simpleRes.cleanPrice(), CompoundingType.SIMPLE, Frequency.ANNUAL);
        assertThat(simpleSolved.rate().doubleValue()).isCloseTo(0.05, within(1e-9));

        PricingResult contRes = pricingService.price(
                Bond.of(ts), settle, new Yield(new BigDecimal("0.05"), CompoundingType.CONTINUOUS, Frequency.ANNUAL));
        Yield contSolved = pricingService.yield(
                Bond.of(ts), settle, contRes.cleanPrice(), CompoundingType.CONTINUOUS, Frequency.ANNUAL);
        assertThat(contSolved.rate().doubleValue()).isCloseTo(0.05, within(1e-9));

        // Direct YieldSolver edge guards
        assertThatThrownBy(() -> YieldSolver.solve(
                new double[0], new double[0], CompoundingConvention.forType(CompoundingType.PERIODIC), 2, 100.0, 0.05))
                .isInstanceOf(YieldNotFoundException.class);
        assertThatThrownBy(() -> YieldSolver.solve(
                new double[] {0.0}, new double[] {1.0}, CompoundingConvention.forType(CompoundingType.PERIODIC), 2, 100.0, 0.05))
                .isInstanceOf(YieldNotFoundException.class);
        assertThat(YieldSolver.solve(
                new double[] {100.0}, new double[] {0.0}, CompoundingConvention.forType(CompoundingType.PERIODIC), 2, 100.0, 0.05))
                .isZero();
        assertThatThrownBy(() -> YieldSolver.solve(
                new double[] {100.0}, new double[] {0.0}, CompoundingConvention.forType(CompoundingType.PERIODIC), 2, 95.0, 0.05))
                .isInstanceOf(YieldNotFoundException.class);
    }
}
