package com.bondengine.curve;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Result of pricing a bond off a {@link ZeroCurve} (optionally with a Z-spread).
 */
public record CurvePricingResult(
        String instrumentId,
        LocalDate valuationDate,
        LocalDate settlementDate,
        BigDecimal faceValue,
        String currency,
        BigDecimal cleanPrice,
        BigDecimal dirtyPrice,
        BigDecimal accruedInterest,
        BigDecimal zSpread,
        CompoundingType spreadCompounding,
        Frequency spreadFrequency,
        InterpolationType interpolation,
        ExtrapolationPolicy extrapolation,
        List<String> curveWarnings) {
}
