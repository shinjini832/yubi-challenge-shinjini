package com.bondengine.curve;

import com.bondengine.common.InvalidMarketDataException;
import java.time.LocalDate;

/**
 * Single market data pillar defined either by year-fraction tenor or by explicit pillar date.
 *
 * @param tenorYears optional year fraction from valuation date (if {@code null}, derived from {@code pillarDate})
 * @param pillarDate optional pillar maturity date (if {@code null}, {@code tenorYears} must be supplied)
 * @param value      quoted zero rate (decimal) or discount factor
 */
public record CurvePillar(Double tenorYears, LocalDate pillarDate, double value) {

    /**
     * Validates pillar completeness and finiteness.
     */
    public CurvePillar {
        if (tenorYears == null && pillarDate == null) {
            throw new InvalidMarketDataException("CurvePillar must supply either tenorYears or pillarDate");
        }
        if (tenorYears != null && (!Double.isFinite(tenorYears) || tenorYears <= 0.0)) {
            throw new InvalidMarketDataException("CurvePillar tenorYears must be finite and > 0: " + tenorYears);
        }
        if (!Double.isFinite(value)) {
            throw new InvalidMarketDataException("CurvePillar value must be finite: " + value);
        }
    }

    /**
     * Creates a tenor-based pillar.
     *
     * @param tenorYears year fraction {@code > 0}
     * @param value      zero rate or discount factor
     * @return pillar instance
     */
    public static CurvePillar ofTenor(double tenorYears, double value) {
        return new CurvePillar(tenorYears, null, value);
    }

    /**
     * Creates a date-based pillar.
     *
     * @param pillarDate date strictly after valuation date
     * @param value      zero rate or discount factor
     * @return pillar instance
     */
    public static CurvePillar ofDate(LocalDate pillarDate, double value) {
        return new CurvePillar(null, pillarDate, value);
    }
}
