package com.bondengine.pricing;

import com.bondengine.calendar.HolidayCalendarRegistry;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.NumericConstants;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.schedule.ScheduleService;
import com.bondengine.schedule.ScheduledFlow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Stateless, thread-safe service for deterministic bond pricing, accrued interest,
 * yield-to-maturity solving, and analytic risk measures.
 */
@Service
public class PricingService {

    private static final int SOLVED_YIELD_SCALE = 12;

    private final ScheduleService scheduleService;

    /**
     * Creates a {@link PricingService} using the supplied {@link ScheduleService}.
     *
     * @param scheduleService schedule generator/cache service
     */
    @Autowired
    public PricingService(ScheduleService scheduleService) {
        this.scheduleService = Objects.requireNonNull(scheduleService, "scheduleService must not be null");
    }

    /**
     * Resolves the settlement date from a trade date by shifting {@code termSheet.settlementLagDays()}
     * business days according to the term sheet's calendar.
     *
     * @param termSheet bond term sheet
     * @param tradeDate trade date
     * @return settled business date
     */
    public LocalDate resolveSettlementDate(TermSheet termSheet, LocalDate tradeDate) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        Objects.requireNonNull(tradeDate, "tradeDate must not be null");
        var calendar = HolidayCalendarRegistry.resolve(termSheet.calendarId());
        return BusinessDayConvention.shiftBusinessDays(tradeDate, termSheet.settlementLagDays(), calendar);
    }

    /**
     * Prices a bond given a scalar yield rate using the term sheet's default compounding and frequency
     * (mapping {@link Frequency#ZERO} to {@link Frequency#ANNUAL}).
     *
     * @param termSheet      validated bond term sheet
     * @param settlementDate settlement date
     * @param yieldRate      annualized decimal yield
     * @return complete pricing result
     */
    public PricingResult price(TermSheet termSheet, LocalDate settlementDate, BigDecimal yieldRate) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        Yield yield = new Yield(yieldRate, termSheet.yieldCompounding(), effectiveYieldFrequency(termSheet));
        return price(Bond.of(termSheet), settlementDate, yield);
    }

    /**
     * Prices a bond for an explicit {@link Yield} and {@code settlementDate}.
     *
     * @param termSheet      validated bond term sheet
     * @param settlementDate settlement date
     * @param yield          yield specification
     * @return complete pricing result
     */
    public PricingResult price(TermSheet termSheet, LocalDate settlementDate, Yield yield) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        return price(Bond.of(termSheet), settlementDate, yield);
    }

    /**
     * Prices a {@link Bond} for an explicit {@link Yield} and {@code settlementDate}.
     *
     * @param bond           validated bond with resolved calendar
     * @param settlementDate settlement date
     * @param yield          yield specification
     * @return complete pricing result
     */
    public PricingResult price(Bond bond, LocalDate settlementDate, Yield yield) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(yield, "yield must not be null");
        validateSettlementDate(bond.termSheet(), settlementDate);

        PreparedFlows prepared = prepareFlows(bond, settlementDate);
        CompoundingConvention compounding = CompoundingConvention.forType(yield.compounding());
        int yieldFreq = yield.compoundingFrequency().periodsPerYear() > 0
                ? yield.compoundingFrequency().periodsPerYear()
                : 1;
        double y = yield.rate().doubleValue();

        double pvSum = 0.0;
        double weightedT = 0.0;
        double dPdy = 0.0;
        double d2Pdy2 = 0.0;

        for (int i = 0; i < prepared.amounts().length; i++) {
            double cf = prepared.amounts()[i];
            double t = prepared.times()[i];
            double df = compounding.discountFactor(y, t, yieldFreq);
            double dDf = compounding.discountFactorDerivative(y, t, yieldFreq);
            double d2Df = compounding.discountFactorSecondDerivative(y, t, yieldFreq);

            double pv = cf * df;
            pvSum += pv;
            weightedT += t * pv;
            dPdy += cf * dDf;
            d2Pdy2 += cf * d2Df;
        }

        BigDecimal dirtyPrice = NumericConstants.toOutputDecimal(pvSum);
        BigDecimal accrued = NumericConstants.roundOutput(prepared.accruedInterest());
        BigDecimal cleanPrice = dirtyPrice.subtract(accrued);

        double macDurVal = pvSum > 0.0 ? weightedT / pvSum : 0.0;
        double modDurVal = pvSum > 0.0 ? -dPdy / pvSum : 0.0;
        double convVal = pvSum > 0.0 ? d2Pdy2 / pvSum : 0.0;
        double dv01Val = -dPdy * 1e-4;

        TermSheet ts = bond.termSheet();
        return new PricingResult(
                ts.instrumentId(),
                settlementDate,
                ts.faceValue(),
                ts.currency(),
                cleanPrice,
                dirtyPrice,
                accrued,
                yield.rate(),
                NumericConstants.toOutputDecimal(macDurVal),
                NumericConstants.toOutputDecimal(modDurVal),
                NumericConstants.toOutputDecimal(convVal),
                NumericConstants.toOutputDecimal(dv01Val),
                ConventionSnapshot.of(ts, yield));
    }

    /**
     * Solves yield-to-maturity from a clean price using the term sheet's default compounding and frequency.
     *
     * @param termSheet      validated bond term sheet
     * @param settlementDate settlement date
     * @param cleanPrice     target clean price in face-value currency units
     * @return solved {@link Yield}
     */
    public Yield yield(TermSheet termSheet, LocalDate settlementDate, BigDecimal cleanPrice) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        return this.yield(
                Bond.of(termSheet),
                settlementDate,
                cleanPrice,
                termSheet.yieldCompounding(),
                effectiveYieldFrequency(termSheet));
    }

    /**
     * Solves yield-to-maturity from a clean price for an explicit compounding convention and frequency.
     *
     * @param bond           validated bond
     * @param settlementDate settlement date
     * @param cleanPrice     target clean price in face-value currency units
     * @param compounding    yield compounding strategy
     * @param yieldFrequency yield compounding frequency
     * @return solved {@link Yield}
     */
    public Yield yield(
            Bond bond,
            LocalDate settlementDate,
            BigDecimal cleanPrice,
            CompoundingType compounding,
            Frequency yieldFrequency) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(compounding, "compounding must not be null");
        Objects.requireNonNull(yieldFrequency, "yieldFrequency must not be null");
        validateSettlementDate(bond.termSheet(), settlementDate);
        if (cleanPrice == null) {
            throw new YieldNotFoundException("cleanPrice must not be null");
        }
        if (compounding == CompoundingType.PERIODIC && yieldFrequency.periodsPerYear() < 1) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_YIELD,
                    "Periodic yield frequency must be >= 1 period/year, got: " + yieldFrequency);
        }

        PreparedFlows prepared = prepareFlows(bond, settlementDate);
        double dirtyTarget = cleanPrice.doubleValue() + prepared.accruedInterest().doubleValue();
        int freq = yieldFrequency.periodsPerYear() > 0 ? yieldFrequency.periodsPerYear() : 1;
        double initialGuess = bond.termSheet().couponRate().doubleValue();

        double solved = YieldSolver.solve(
                prepared.amounts(),
                prepared.times(),
                CompoundingConvention.forType(compounding),
                freq,
                dirtyTarget,
                initialGuess);

        return new Yield(
                NumericConstants.toOutputDecimal(solved, SOLVED_YIELD_SCALE),
                compounding,
                yieldFrequency);
    }

    /**
     * Computes analytic risk measures for a bond at the given {@link Yield} and {@code settlementDate}.
     *
     * @param termSheet      validated bond term sheet
     * @param settlementDate settlement date
     * @param yield          yield specification
     * @return analytic risk measures
     */
    public RiskMeasures risk(TermSheet termSheet, LocalDate settlementDate, Yield yield) {
        return price(termSheet, settlementDate, yield).toRiskMeasures();
    }

    /**
     * Computes analytic risk measures for a {@link Bond} at the given {@link Yield} and {@code settlementDate}.
     *
     * @param bond           validated bond
     * @param settlementDate settlement date
     * @param yield          yield specification
     * @return analytic risk measures
     */
    public RiskMeasures risk(Bond bond, LocalDate settlementDate, Yield yield) {
        return price(bond, settlementDate, yield).toRiskMeasures();
    }

    private PreparedFlows prepareFlows(Bond bond, LocalDate settlementDate) {
        TermSheet ts = bond.termSheet();
        DayCountConvention dayCount = DayCountRegistry.get(ts.dayCount());
        List<ScheduledFlow> allFlows = scheduleService.generateDetailed(bond);

        // First cash flow whose payment date is strictly after settlementDate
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

        BigDecimal accrued = BigDecimal.ZERO;
        LocalDate prevDate = settlementDate;
        double cumulativeTime = 0.0;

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

            BigDecimal effectiveInterest = exCoupon ? BigDecimal.ZERO : cf.interest();
            amounts[j] = effectiveInterest.add(cf.principal()).doubleValue();

            double dt = dayCount.yearFraction(prevDate, cf.paymentDate(), sf.refStart(), sf.refEnd());
            cumulativeTime += dt;
            times[j] = cumulativeTime;
            prevDate = cf.paymentDate();
        }

        return new PreparedFlows(amounts, times, accrued);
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

    private static Frequency effectiveYieldFrequency(TermSheet termSheet) {
        return termSheet.frequency() == Frequency.ZERO ? Frequency.ANNUAL : termSheet.frequency();
    }

    private static void validateSettlementDate(TermSheet ts, LocalDate settlementDate) {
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
                    "settlementDate (" + settlementDate + ") must be strictly before maturityDate (" + ts.maturityDate() + ")");
        }
    }

    private record PreparedFlows(double[] amounts, double[] times, BigDecimal accruedInterest) {
    }
}
