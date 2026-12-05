package com.bondengine.api.dto;

import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AccrualRule;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Validated REST request DTO for a bond term sheet.
 */
public record TermSheetDto(
        String instrumentId,
        @NotNull(message = "faceValue is required")
        @DecimalMin(value = "0", inclusive = false, message = "faceValue must be > 0")
        BigDecimal faceValue,
        @NotBlank(message = "currency is required")
        @Pattern(regexp = "[A-Za-z]{3}", message = "currency must be a 3-letter ISO code")
        String currency,
        @NotNull(message = "couponRate is required")
        @DecimalMin(value = "0", message = "couponRate must be >= 0")
        BigDecimal couponRate,
        @NotNull(message = "issueDate is required")
        LocalDate issueDate,
        LocalDate datedDate,
        @NotNull(message = "maturityDate is required")
        LocalDate maturityDate,
        LocalDate firstCouponDate,
        LocalDate penultimateCouponDate,
        @NotNull(message = "frequency is required")
        Frequency frequency,
        @NotNull(message = "dayCount is required")
        DayCountType dayCount,
        @NotNull(message = "businessDayConvention is required")
        BusinessDayConventionType businessDayConvention,
        @NotBlank(message = "calendarId is required")
        String calendarId,
        AccrualRule accrualRule,
        CompoundingType yieldCompounding,
        @Min(value = 0, message = "settlementLagDays must be >= 0")
        Integer settlementLagDays,
        @Min(value = 0, message = "exCouponDays must be >= 0")
        Integer exCouponDays,
        @Valid
        List<@Valid AmortizationStepDto> amortizationSchedule) {
}
