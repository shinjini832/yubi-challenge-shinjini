package com.bondengine.curve;

import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountConvention;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable, validated zero-rate and discount-factor curve anchored to a valuation date.
 * Thread-safe and deterministic via {@link StrictMath}.
 */
public final class ZeroCurve {

    private final LocalDate valuationDate;
    private final DayCountType dayCount;
    private final CompoundingType compounding;
    private final Frequency compoundingFrequency;
    private final InterpolationType interpolation;
    private final ExtrapolationPolicy extrapolation;
    private final double[] tenors;
    private final double[] zeroRates;
    private final double[] discountFactors;
    private final List<String> warnings;
    private final CurveInterpolator interpolator;

    private ZeroCurve(
            LocalDate valuationDate,
            DayCountType dayCount,
            CompoundingType compounding,
            Frequency compoundingFrequency,
            InterpolationType interpolation,
            ExtrapolationPolicy extrapolation,
            double[] tenors,
            double[] zeroRates,
            double[] discountFactors,
            List<String> warnings) {
        this.valuationDate = valuationDate;
        this.dayCount = dayCount;
        this.compounding = compounding;
        this.compoundingFrequency = compoundingFrequency;
        this.interpolation = interpolation;
        this.extrapolation = extrapolation;
        this.tenors = tenors;
        this.zeroRates = zeroRates;
        this.discountFactors = discountFactors;
        this.warnings = List.copyOf(warnings);
        this.interpolator = switch (interpolation) {
            case LINEAR_ZERO_RATE -> CurveInterpolator.LinearZeroRate.INSTANCE;
            case LOG_LINEAR_DF -> CurveInterpolator.LogLinearDf.INSTANCE;
            case MONOTONE_CUBIC_ZERO -> new CurveInterpolator.MonotoneCubicZero(tenors, zeroRates);
        };
    }

    /**
     * Validates {@link MarketData} and builds an immutable {@link ZeroCurve}.
     *
     * @param data market data input
     * @return validated zero curve
     */
    public static ZeroCurve fromMarketData(MarketData data) {
        Objects.requireNonNull(data, "MarketData must not be null");
        DayCountConvention dc = DayCountRegistry.get(data.dayCount());
        CompoundingConvention comp = CompoundingConvention.forType(data.compounding());
        int freq = data.compoundingFrequency().periodsPerYear() > 0
                ? data.compoundingFrequency().periodsPerYear()
                : 1;

        List<CurvePillar> pillars = data.pillars();
        int n = pillars.size();
        double[] tenors = new double[n];
        double[] rates = new double[n];
        double[] dfs = new double[n];
        List<String> warnings = new ArrayList<>();

        for (int i = 0; i < n; i++) {
            CurvePillar p = pillars.get(i);
            double t;
            if (p.tenorYears() != null) {
                t = p.tenorYears();
            } else {
                LocalDate pDate = p.pillarDate();
                if (!pDate.isAfter(data.valuationDate())) {
                    throw new InvalidMarketDataException(
                            "Pillar date (" + pDate + ") must be strictly after valuationDate ("
                                    + data.valuationDate() + ")");
                }
                t = dc.yearFraction(data.valuationDate(), pDate);
            }
            if (!Double.isFinite(t) || t <= 0.0) {
                throw new InvalidMarketDataException("Pillar tenor must be finite and > 0, got: " + t);
            }
            if (i > 0 && t <= tenors[i - 1]) {
                throw new InvalidMarketDataException(
                        "Curve pillar tenors must be strictly increasing and unique: "
                                + tenors[i - 1] + " then " + t);
            }

            double r;
            double df;
            if (data.quoteType() == CurveQuoteType.ZERO_RATE) {
                r = p.value();
                try {
                    df = comp.discountFactor(r, t, freq);
                } catch (RuntimeException ex) {
                    throw new InvalidMarketDataException("Invalid zero rate at tenor " + t + ": " + r);
                }
            } else {
                df = p.value();
                if (!Double.isFinite(df) || df <= 0.0) {
                    throw new InvalidMarketDataException(
                            "Discount factor must be finite and > 0 at tenor " + t + ", got: " + df);
                }
                r = discountFactorToZeroRate(df, t, data.compounding(), freq);
            }

            if (!Double.isFinite(df) || df <= 0.0) {
                throw new InvalidMarketDataException(
                        "Derived discount factor must be finite and > 0 at tenor " + t + ", got: " + df);
            }

            if (i > 0 && df > dfs[i - 1]) {
                String msg = "Non-monotonic discount factor at tenor " + t + ": " + df + " > " + dfs[i - 1];
                if (data.rejectNonMonotonicDf()) {
                    throw new InvalidMarketDataException(msg);
                }
                warnings.add(msg);
            }

            tenors[i] = t;
            rates[i] = r;
            dfs[i] = df;
        }

        return new ZeroCurve(
                data.valuationDate(),
                data.dayCount(),
                data.compounding(),
                data.compoundingFrequency(),
                data.interpolation(),
                data.extrapolation(),
                tenors,
                rates,
                dfs,
                warnings);
    }

    /**
     * Converts a positive discount factor at tenor {@code t > 0} into an annualized zero rate.
     */
    static double discountFactorToZeroRate(
            double df, double t, CompoundingType compounding, int freq) {
        return switch (compounding) {
            case CONTINUOUS -> -StrictMath.log(df) / t;
            case PERIODIC -> freq * (StrictMath.pow(df, -1.0 / (freq * t)) - 1.0);
            case SIMPLE -> (1.0 / df - 1.0) / t;
        };
    }

    /**
     * Returns the discount factor {@code DF(t)} at year fraction {@code t >= 0}.
     *
     * @param t year fraction from {@link #valuationDate}
     * @return positive discount factor
     */
    public double discountFactor(double t) {
        if (!Double.isFinite(t) || t < 0.0) {
            throw new InvalidMarketDataException("Year fraction t must be finite and >= 0, got: " + t);
        }
        if (t == 0.0) {
            return 1.0;
        }
        CompoundingConvention comp = CompoundingConvention.forType(compounding);
        int freq = compoundingFrequency.periodsPerYear() > 0 ? compoundingFrequency.periodsPerYear() : 1;

        if (t < tenors[0] || t > tenors[tenors.length - 1]) {
            if (extrapolation == ExtrapolationPolicy.ERROR) {
                throw new InvalidMarketDataException(
                        "Tenor " + t + " is outside curve range [" + tenors[0] + ", " + tenors[tenors.length - 1] + "]");
            }
            if (interpolation == InterpolationType.LOG_LINEAR_DF) {
                int idx = t < tenors[0] ? 0 : tenors.length - 1;
                double logRate = StrictMath.log(discountFactors[idx]) / tenors[idx];
                return StrictMath.exp(logRate * t);
            }
            double flatRate = t < tenors[0] ? zeroRates[0] : zeroRates[zeroRates.length - 1];
            return comp.discountFactor(flatRate, t, freq);
        }

        return interpolator.discountFactor(t, tenors, zeroRates, discountFactors, comp, freq);
    }

    /**
     * Returns the discount factor for a calendar date on or after {@link #valuationDate}.
     *
     * @param date target date
     * @return discount factor
     */
    public double discountFactor(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        if (date.isBefore(valuationDate)) {
            throw new InvalidMarketDataException(
                    "Target date (" + date + ") precedes curve valuationDate (" + valuationDate + ")");
        }
        if (date.equals(valuationDate)) {
            return 1.0;
        }
        double t = DayCountRegistry.get(dayCount).yearFraction(valuationDate, date);
        return discountFactor(t);
    }

    /**
     * Returns the zero rate (in {@link #compounding} convention) at tenor {@code t > 0}.
     *
     * @param t year fraction {@code > 0}
     * @return zero rate
     */
    public double zeroRate(double t) {
        if (!Double.isFinite(t) || t <= 0.0) {
            throw new InvalidMarketDataException("Year fraction t must be finite and > 0 for zeroRate, got: " + t);
        }
        CompoundingConvention comp = CompoundingConvention.forType(compounding);
        int freq = compoundingFrequency.periodsPerYear() > 0 ? compoundingFrequency.periodsPerYear() : 1;

        if (t < tenors[0] || t > tenors[tenors.length - 1]) {
            if (extrapolation == ExtrapolationPolicy.ERROR) {
                throw new InvalidMarketDataException(
                        "Tenor " + t + " is outside curve range [" + tenors[0] + ", " + tenors[tenors.length - 1] + "]");
            }
            if (interpolation == InterpolationType.LOG_LINEAR_DF) {
                double df = discountFactor(t);
                return discountFactorToZeroRate(df, t, compounding, freq);
            }
            return t < tenors[0] ? zeroRates[0] : zeroRates[zeroRates.length - 1];
        }

        return interpolator.zeroRate(t, tenors, zeroRates, discountFactors, comp, freq);
    }

    public LocalDate valuationDate() {
        return valuationDate;
    }

    public DayCountType dayCount() {
        return dayCount;
    }

    public CompoundingType compounding() {
        return compounding;
    }

    public Frequency compoundingFrequency() {
        return compoundingFrequency;
    }

    public InterpolationType interpolation() {
        return interpolation;
    }

    public ExtrapolationPolicy extrapolation() {
        return extrapolation;
    }

    public double[] tenors() {
        return tenors.clone();
    }

    public double[] zeroRates() {
        return zeroRates.clone();
    }

    public double[] discountFactors() {
        return discountFactors.clone();
    }

    public List<String> warnings() {
        return warnings;
    }
}
