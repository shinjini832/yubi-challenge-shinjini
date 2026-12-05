package com.bondengine.curve;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.NumericConstants;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.pricing.BondFlowSupport;
import com.bondengine.pricing.YieldSolver;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Stateless, thread-safe service for pricing bonds off a {@link ZeroCurve} and solving Z-spreads.
 */
@Service
public class CurvePricingService {

    private static final int ZSPREAD_SCALE = 12;

    private final ScheduleService scheduleService;

    /**
     * Creates a {@link CurvePricingService}.
     *
     * @param scheduleService schedule service used to generate/fetch cash flows
     */
    @Autowired
    public CurvePricingService(ScheduleService scheduleService) {
        this.scheduleService = Objects.requireNonNull(scheduleService, "scheduleService must not be null");
    }

    /**
     * Prices a bond off {@code curve} with zero spread.
     *
     * @param termSheet      bond term sheet
     * @param settlementDate settlement date (on or after {@code curve.valuationDate()})
     * @param curve          validated zero curve
     * @return curve pricing result
     */
    public CurvePricingResult price(TermSheet termSheet, LocalDate settlementDate, ZeroCurve curve) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        return priceWithZSpread(
                Bond.of(termSheet),
                settlementDate,
                curve,
                BigDecimal.ZERO,
                curve.compounding(),
                curve.compoundingFrequency());
    }

    /**
     * Prices a {@link Bond} off {@code curve} with an explicit constant Z-spread.
     *
     * @param bond              validated bond
     * @param settlementDate    settlement date (on or after {@code curve.valuationDate()})
     * @param curve             validated zero curve
     * @param zSpread           constant annualized spread (decimal, e.g. {@code 0.01} for 100 bps)
     * @param spreadCompounding compounding convention applied to {@code zSpread}
     * @param spreadFrequency   compounding frequency for periodic spreads
     * @return curve pricing result
     */
    public CurvePricingResult priceWithZSpread(
            Bond bond,
            LocalDate settlementDate,
            ZeroCurve curve,
            BigDecimal zSpread,
            CompoundingType spreadCompounding,
            Frequency spreadFrequency) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(curve, "curve must not be null");
        Objects.requireNonNull(zSpread, "zSpread must not be null");
        Objects.requireNonNull(spreadCompounding, "spreadCompounding must not be null");
        Objects.requireNonNull(spreadFrequency, "spreadFrequency must not be null");

        CurveFlowContext ctx = prepareFlows(bond, settlementDate, curve);
        CompoundingConvention spreadConv = CompoundingConvention.forType(spreadCompounding);
        int freq = spreadFrequency.periodsPerYear() > 0 ? spreadFrequency.periodsPerYear() : 1;
        double z = zSpread.doubleValue();

        double pvSum = 0.0;
        for (int i = 0; i < ctx.amounts().length; i++) {
            double totalDf = spreadDiscountFactor(
                    ctx.curveDfs()[i],
                    ctx.timesFromSettle()[i],
                    z,
                    spreadConv,
                    spreadCompounding,
                    freq);
            pvSum += ctx.amounts()[i] * totalDf;
        }

        BigDecimal dirtyPrice = NumericConstants.toOutputDecimal(pvSum);
        BigDecimal accrued = NumericConstants.roundOutput(ctx.accruedInterest());
        BigDecimal cleanPrice = dirtyPrice.subtract(accrued);

        TermSheet ts = bond.termSheet();
        return new CurvePricingResult(
                ts.instrumentId(),
                curve.valuationDate(),
                settlementDate,
                ts.faceValue(),
                ts.currency(),
                cleanPrice,
                dirtyPrice,
                accrued,
                zSpread,
                spreadCompounding,
                spreadFrequency,
                curve.interpolation(),
                curve.extrapolation(),
                curve.warnings());
    }

    /**
     * Solves the constant Z-spread over {@code curve} that reprices {@code termSheet}
     * to {@code cleanPrice} using the curve's compounding convention.
     *
     * @param termSheet      bond term sheet
     * @param settlementDate settlement date
     * @param curve          validated zero curve
     * @param cleanPrice     observed market clean price
     * @return solved Z-spread (decimal)
     */
    public BigDecimal zSpread(
            TermSheet termSheet, LocalDate settlementDate, ZeroCurve curve, BigDecimal cleanPrice) {
        Objects.requireNonNull(termSheet, "termSheet must not be null");
        Objects.requireNonNull(curve, "curve must not be null");
        return zSpread(
                Bond.of(termSheet),
                settlementDate,
                curve,
                cleanPrice,
                curve.compounding(),
                curve.compoundingFrequency());
    }

    /**
     * Solves the constant Z-spread over {@code curve} that reprices {@code bond}
     * to {@code cleanPrice} under the specified spread compounding convention,
     * reusing {@link YieldSolver}.
     *
     * @param bond              validated bond
     * @param settlementDate    settlement date
     * @param curve             validated zero curve
     * @param cleanPrice        observed market clean price
     * @param spreadCompounding spread compounding convention
     * @param spreadFrequency   spread frequency
     * @return solved Z-spread (decimal)
     */
    public BigDecimal zSpread(
            Bond bond,
            LocalDate settlementDate,
            ZeroCurve curve,
            BigDecimal cleanPrice,
            CompoundingType spreadCompounding,
            Frequency spreadFrequency) {
        Objects.requireNonNull(bond, "bond must not be null");
        Objects.requireNonNull(curve, "curve must not be null");
        Objects.requireNonNull(spreadCompounding, "spreadCompounding must not be null");
        Objects.requireNonNull(spreadFrequency, "spreadFrequency must not be null");
        if (cleanPrice == null) {
            throw new YieldNotFoundException("cleanPrice must not be null");
        }
        if (spreadCompounding == CompoundingType.PERIODIC && spreadFrequency.periodsPerYear() < 1) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_YIELD,
                    "Periodic spread frequency must be >= 1 period/year, got: " + spreadFrequency);
        }

        CurveFlowContext ctx = prepareFlows(bond, settlementDate, curve);
        double dirtyTarget = cleanPrice.doubleValue() + ctx.accruedInterest().doubleValue();
        int freq = spreadFrequency.periodsPerYear() > 0 ? spreadFrequency.periodsPerYear() : 1;
        CompoundingConvention spreadConv = CompoundingConvention.forType(spreadCompounding);

        double[] baseZeroRates = new double[ctx.amounts().length];
        double domainMin = spreadCompounding == CompoundingType.CONTINUOUS ? -1e9 : Double.NEGATIVE_INFINITY;
        for (int i = 0; i < ctx.amounts().length; i++) {
            double t = ctx.timesFromSettle()[i];
            if (t > 0.0) {
                baseZeroRates[i] = ZeroCurve.discountFactorToZeroRate(
                        ctx.curveDfs()[i], t, spreadCompounding, freq);
                if (spreadCompounding == CompoundingType.PERIODIC) {
                    domainMin = Math.max(domainMin, -freq - baseZeroRates[i] + 1e-9);
                } else if (spreadCompounding == CompoundingType.SIMPLE) {
                    domainMin = Math.max(domainMin, (-1.0 / t) - baseZeroRates[i] + 1e-9);
                }
            }
        }

        double solved = YieldSolver.solveBracketed(
                z -> evalZSpreadPrice(ctx, baseZeroRates, z, spreadConv, spreadCompounding, freq),
                z -> evalZSpreadDerivative(ctx, baseZeroRates, z, spreadConv, spreadCompounding, freq),
                domainMin,
                spreadCompounding == CompoundingType.CONTINUOUS,
                dirtyTarget,
                0.0);
        return NumericConstants.toOutputDecimal(solved, ZSPREAD_SCALE);
    }

    private static double evalZSpreadPrice(
            CurveFlowContext ctx,
            double[] baseZeroRates,
            double z,
            CompoundingConvention spreadConv,
            CompoundingType spreadCompounding,
            int freq) {
        double sum = 0.0;
        for (int i = 0; i < ctx.amounts().length; i++) {
            double t = ctx.timesFromSettle()[i];
            if (t == 0.0) {
                sum += ctx.amounts()[i] * ctx.curveDfs()[i];
            } else if (spreadCompounding == CompoundingType.CONTINUOUS) {
                sum += ctx.amounts()[i] * ctx.curveDfs()[i] * spreadConv.discountFactor(z, t, freq);
            } else {
                sum += ctx.amounts()[i] * spreadConv.discountFactor(baseZeroRates[i] + z, t, freq);
            }
        }
        return sum;
    }

    private static double evalZSpreadDerivative(
            CurveFlowContext ctx,
            double[] baseZeroRates,
            double z,
            CompoundingConvention spreadConv,
            CompoundingType spreadCompounding,
            int freq) {
        double dp = 0.0;
        for (int i = 0; i < ctx.amounts().length; i++) {
            double t = ctx.timesFromSettle()[i];
            if (t == 0.0) {
                continue;
            } else if (spreadCompounding == CompoundingType.CONTINUOUS) {
                dp += ctx.amounts()[i] * ctx.curveDfs()[i] * spreadConv.discountFactorDerivative(z, t, freq);
            } else {
                dp += ctx.amounts()[i] * spreadConv.discountFactorDerivative(baseZeroRates[i] + z, t, freq);
            }
        }
        return dp;
    }

    private static double spreadDiscountFactor(
            double curveDf,
            double t,
            double z,
            CompoundingConvention spreadConv,
            CompoundingType spreadCompounding,
            int freq) {
        if (t == 0.0) {
            return curveDf;
        }
        if (spreadCompounding == CompoundingType.CONTINUOUS) {
            return curveDf * spreadConv.discountFactor(z, t, freq);
        }
        double baseZero = ZeroCurve.discountFactorToZeroRate(curveDf, t, spreadCompounding, freq);
        return spreadConv.discountFactor(baseZero + z, t, freq);
    }

    private CurveFlowContext prepareFlows(Bond bond, LocalDate settlementDate, ZeroCurve curve) {
        if (settlementDate != null && settlementDate.isBefore(curve.valuationDate())) {
            throw new InvalidMarketDataException(
                    "Curve valuationDate (" + curve.valuationDate() + ") is after settlementDate ("
                            + settlementDate + ")");
        }
        BondFlowSupport.ProjectedFlows projected = BondFlowSupport.project(bond, settlementDate, scheduleService);

        double dfSettle = curve.discountFactor(settlementDate);
        double[] curveDfs = new double[projected.amounts().length];
        for (int i = 0; i < projected.amounts().length; i++) {
            curveDfs[i] = curve.discountFactor(projected.paymentDates()[i]) / dfSettle;
        }
        return new CurveFlowContext(projected.amounts(), curveDfs, projected.times(), projected.accruedInterest());
    }

    private record CurveFlowContext(
            double[] amounts, double[] curveDfs, double[] timesFromSettle, BigDecimal accruedInterest) {
    }
}
