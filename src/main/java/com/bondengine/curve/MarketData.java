package com.bondengine.curve;

import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import java.time.LocalDate;
import java.util.List;

/**
 * Validated market-data snapshot anchored to an explicit {@code valuationDate} (never the system clock).
 */
public record MarketData(
        LocalDate valuationDate,
        LocalDate quoteDate,
        int maxStaleDays,
        DayCountType dayCount,
        CurveQuoteType quoteType,
        CompoundingType compounding,
        Frequency compoundingFrequency,
        InterpolationType interpolation,
        ExtrapolationPolicy extrapolation,
        boolean rejectNonMonotonicDf,
        List<CurvePillar> pillars) {

    /**
     * Validates structural market-data invariants and stale-date policy against {@code valuationDate}.
     */
    public MarketData {
        if (valuationDate == null) {
            throw new InvalidMarketDataException("MarketData valuationDate must not be null");
        }
        if (maxStaleDays < 0) {
            throw new InvalidMarketDataException("maxStaleDays must be >= 0: " + maxStaleDays);
        }
        if (quoteDate != null) {
            if (quoteDate.isAfter(valuationDate)) {
                throw new InvalidMarketDataException(
                        "MarketData quoteDate (" + quoteDate + ") is in the future relative to valuationDate ("
                                + valuationDate + ")");
            }
            long ageDays = java.time.temporal.ChronoUnit.DAYS.between(quoteDate, valuationDate);
            if (ageDays > maxStaleDays) {
                throw new InvalidMarketDataException(
                        "Stale MarketData: quoteDate " + quoteDate + " is " + ageDays
                                + " days older than valuationDate " + valuationDate
                                + " (maxStaleDays=" + maxStaleDays + ")");
            }
        }
        if (dayCount == null) {
            dayCount = DayCountType.ACT_365_FIXED;
        }
        if (quoteType == null) {
            throw new InvalidMarketDataException("MarketData quoteType must not be null");
        }
        if (compounding == null) {
            compounding = CompoundingType.CONTINUOUS;
        }
        if (compoundingFrequency == null) {
            compoundingFrequency = Frequency.ANNUAL;
        }
        if (compounding == CompoundingType.PERIODIC && compoundingFrequency.periodsPerYear() < 1) {
            throw new InvalidMarketDataException(
                    "Periodic curve compounding requires frequency >= 1 period/year, got: " + compoundingFrequency);
        }
        if (interpolation == null) {
            interpolation = InterpolationType.LINEAR_ZERO_RATE;
        }
        if (extrapolation == null) {
            extrapolation = ExtrapolationPolicy.FLAT;
        }
        if (pillars == null || pillars.isEmpty()) {
            throw new InvalidMarketDataException("MarketData must contain at least one pillar");
        }
        pillars = List.copyOf(pillars);
    }

    /**
     * Returns a fluent builder for {@link MarketData}.
     *
     * @return builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Builder for {@link MarketData}.
     */
    public static final class Builder {
        private LocalDate valuationDate;
        private LocalDate quoteDate;
        private int maxStaleDays = 0;
        private DayCountType dayCount = DayCountType.ACT_365_FIXED;
        private CurveQuoteType quoteType = CurveQuoteType.ZERO_RATE;
        private CompoundingType compounding = CompoundingType.CONTINUOUS;
        private Frequency compoundingFrequency = Frequency.ANNUAL;
        private InterpolationType interpolation = InterpolationType.LINEAR_ZERO_RATE;
        private ExtrapolationPolicy extrapolation = ExtrapolationPolicy.FLAT;
        private boolean rejectNonMonotonicDf = true;
        private List<CurvePillar> pillars;

        private Builder() {
        }

        public Builder valuationDate(LocalDate valuationDate) {
            this.valuationDate = valuationDate;
            return this;
        }

        public Builder quoteDate(LocalDate quoteDate) {
            this.quoteDate = quoteDate;
            return this;
        }

        public Builder maxStaleDays(int maxStaleDays) {
            this.maxStaleDays = maxStaleDays;
            return this;
        }

        public Builder dayCount(DayCountType dayCount) {
            this.dayCount = dayCount;
            return this;
        }

        public Builder quoteType(CurveQuoteType quoteType) {
            this.quoteType = quoteType;
            return this;
        }

        public Builder compounding(CompoundingType compounding) {
            this.compounding = compounding;
            return this;
        }

        public Builder compoundingFrequency(Frequency compoundingFrequency) {
            this.compoundingFrequency = compoundingFrequency;
            return this;
        }

        public Builder interpolation(InterpolationType interpolation) {
            this.interpolation = interpolation;
            return this;
        }

        public Builder extrapolation(ExtrapolationPolicy extrapolation) {
            this.extrapolation = extrapolation;
            return this;
        }

        public Builder rejectNonMonotonicDf(boolean rejectNonMonotonicDf) {
            this.rejectNonMonotonicDf = rejectNonMonotonicDf;
            return this;
        }

        public Builder pillars(List<CurvePillar> pillars) {
            this.pillars = pillars;
            return this;
        }

        public MarketData build() {
            return new MarketData(
                    valuationDate,
                    quoteDate,
                    maxStaleDays,
                    dayCount,
                    quoteType,
                    compounding,
                    compoundingFrequency,
                    interpolation,
                    extrapolation,
                    rejectNonMonotonicDf,
                    pillars);
        }
    }
}
