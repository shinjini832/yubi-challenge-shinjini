package com.bondengine.pricing;

import com.bondengine.calendar.HolidayCalendarRegistry;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.NumericConstants;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.LocalDate;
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

        BondFlowSupport.ProjectedFlows projected = BondFlowSupport.project(bond, settlementDate, scheduleService);
        CompoundingConvention compounding = CompoundingConvention.forType(yield.compounding());
        int yieldFreq = yield.compoundingFrequency().periodsPerYear() > 0
                ? yield.compoundingFrequency().periodsPerYear()
                : 1;
        double y = yield.rate().doubleValue();

        double pvSum = 0.0;
        double weightedT = 0.0;
        double dPdy = 0.0;
        double d2Pdy2 = 0.0;

        for (int i = 0; i < projected.amounts().length; i++) {
            double cf = projected.amounts()[i];
            double t = projected.times()[i];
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
        BigDecimal accrued = NumericConstants.roundOutput(projected.accruedInterest());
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
        if (cleanPrice == null) {
            throw new YieldNotFoundException("cleanPrice must not be null");
        }
        if (compounding == CompoundingType.PERIODIC && yieldFrequency.periodsPerYear() < 1) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_YIELD,
                    "Periodic yield frequency must be >= 1 period/year, got: " + yieldFrequency);
        }

        BondFlowSupport.ProjectedFlows projected = BondFlowSupport.project(bond, settlementDate, scheduleService);
        double dirtyTarget = cleanPrice.doubleValue() + projected.accruedInterest().doubleValue();
        int freq = yieldFrequency.periodsPerYear() > 0 ? yieldFrequency.periodsPerYear() : 1;
        double initialGuess = bond.termSheet().couponRate().doubleValue();

        double solved = YieldSolver.solve(
                projected.amounts(),
                projected.times(),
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

    private static Frequency effectiveYieldFrequency(TermSheet termSheet) {
        return termSheet.frequency() == Frequency.ZERO ? Frequency.ANNUAL : termSheet.frequency();
    }
}
