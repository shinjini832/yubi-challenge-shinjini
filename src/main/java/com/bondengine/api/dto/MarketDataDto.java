package com.bondengine.api.dto;

import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.curve.CurveQuoteType;
import com.bondengine.curve.ExtrapolationPolicy;
import com.bondengine.curve.InterpolationType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * Validated market-data curve request DTO.
 */
public record MarketDataDto(
        @NotNull(message = "valuationDate is required")
        LocalDate valuationDate,
        LocalDate quoteDate,
        @Min(value = 0, message = "maxStaleDays must be >= 0")
        Integer maxStaleDays,
        DayCountType dayCount,
        @NotNull(message = "quoteType is required")
        CurveQuoteType quoteType,
        CompoundingType compounding,
        Frequency compoundingFrequency,
        InterpolationType interpolation,
        ExtrapolationPolicy extrapolation,
        Boolean rejectNonMonotonicDf,
        @NotEmpty(message = "pillars must not be empty")
        @Valid
        List<@Valid CurvePillarDto> pillars) {
}
