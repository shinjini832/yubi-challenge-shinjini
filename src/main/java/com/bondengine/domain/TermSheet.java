package com.bondengine.domain;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;

/**
 * Immutable validated bond term sheet driving schedule generation and pricing without hardcoding.
 */
public record TermSheet(
        String instrumentId,
        BigDecimal faceValue,
        String currency,
        BigDecimal couponRate,
        LocalDate issueDate,
        LocalDate datedDate,
        LocalDate maturityDate,
        LocalDate firstCouponDate,
        LocalDate penultimateCouponDate,
        Frequency frequency,
        DayCountType dayCount,
        BusinessDayConventionType businessDayConvention,
        String calendarId,
        AccrualRule accrualRule,
        CompoundingType yieldCompounding,
        int settlementLagDays,
        int exCouponDays,
        List<AmortizationStep> amortizationSchedule) {

    /**
     * Validates all term-sheet invariants upon construction.
     */
    public TermSheet {
        instrumentId = instrumentId == null ? "" : instrumentId.trim();

        if (faceValue == null || faceValue.signum() <= 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_FACE_VALUE, "faceValue must be > 0, got: " + faceValue);
        }
        if (currency == null || currency.isBlank()) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "currency must not be blank");
        }
        String normalizedCurrency = currency.trim().toUpperCase(Locale.ROOT);
        if (!normalizedCurrency.matches("[A-Z]{3}")) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_MONEY, "currency must be a 3-letter ISO code: " + currency);
        }
        currency = normalizedCurrency;

        if (couponRate == null || couponRate.signum() < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_COUPON_RATE, "couponRate must be >= 0, got: " + couponRate);
        }
        if (frequency == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_FREQUENCY, "frequency must not be null");
        }
        if (frequency == Frequency.ZERO && couponRate.signum() != 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_COUPON_RATE,
                    "Zero-coupon bond (frequency=ZERO) must have couponRate == 0, got: " + couponRate);
        }
        if (issueDate == null || maturityDate == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "issueDate and maturityDate must not be null");
        }
        if (datedDate == null) {
            datedDate = issueDate;
        }
        if (!issueDate.isBefore(maturityDate)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_DATE_RANGE,
                    "issueDate (" + issueDate + ") must be strictly before maturityDate (" + maturityDate + ")");
        }
        if (!datedDate.isBefore(maturityDate)) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_DATE_RANGE,
                    "datedDate (" + datedDate + ") must be strictly before maturityDate (" + maturityDate + ")");
        }

        if (firstCouponDate != null) {
            if (!firstCouponDate.isAfter(datedDate) || firstCouponDate.isAfter(maturityDate)) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_STUB_DATES,
                        "firstCouponDate (" + firstCouponDate + ") must satisfy datedDate < firstCouponDate <= maturityDate");
            }
            if (frequency == Frequency.ZERO && !firstCouponDate.equals(maturityDate)) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_STUB_DATES,
                        "Zero-coupon bond cannot define firstCouponDate before maturityDate");
            }
        }
        if (penultimateCouponDate != null) {
            if (!penultimateCouponDate.isAfter(datedDate) || !penultimateCouponDate.isBefore(maturityDate)) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_STUB_DATES,
                        "penultimateCouponDate (" + penultimateCouponDate + ") must satisfy datedDate < penultimateCouponDate < maturityDate");
            }
            if (firstCouponDate != null && penultimateCouponDate.isBefore(firstCouponDate)) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_STUB_DATES,
                        "penultimateCouponDate (" + penultimateCouponDate + ") must not precede firstCouponDate (" + firstCouponDate + ")");
            }
            if (frequency == Frequency.ZERO) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_STUB_DATES,
                        "Zero-coupon bond cannot define penultimateCouponDate");
            }
        }

        if (dayCount == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "dayCount must not be null");
        }
        if (businessDayConvention == null) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "businessDayConvention must not be null");
        }
        if (calendarId == null || calendarId.isBlank()) {
            throw new InvalidTermSheetException(
                    ErrorCode.MISSING_REQUIRED_FIELD, "calendarId must not be blank");
        }
        calendarId = calendarId.trim();

        if (accrualRule == null) {
            accrualRule = AccrualRule.UNADJUSTED;
        }
        if (yieldCompounding == null) {
            yieldCompounding = CompoundingType.PERIODIC;
        }
        if (settlementLagDays < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_SETTLEMENT_LAG,
                    "settlementLagDays must be >= 0, got: " + settlementLagDays);
        }
        if (exCouponDays < 0) {
            throw new InvalidTermSheetException(
                    ErrorCode.INVALID_EX_COUPON_DAYS,
                    "exCouponDays must be >= 0, got: " + exCouponDays);
        }

        if (amortizationSchedule == null || amortizationSchedule.isEmpty()) {
            amortizationSchedule = List.of();
        } else {
            List<AmortizationStep> copy = List.copyOf(amortizationSchedule);
            LocalDate prevDate = null;
            BigDecimal sum = BigDecimal.ZERO;
            for (AmortizationStep step : copy) {
                if (step == null) {
                    throw new InvalidTermSheetException(
                            ErrorCode.INVALID_AMORTIZATION_SCHEDULE, "Amortization step must not be null");
                }
                if (!step.paymentDate().isAfter(datedDate) || step.paymentDate().isAfter(maturityDate)) {
                    throw new InvalidTermSheetException(
                            ErrorCode.INVALID_AMORTIZATION_SCHEDULE,
                            "Amortization step date (" + step.paymentDate() + ") must lie in (datedDate, maturityDate]");
                }
                if (prevDate != null && !step.paymentDate().isAfter(prevDate)) {
                    throw new InvalidTermSheetException(
                            ErrorCode.INVALID_AMORTIZATION_SCHEDULE,
                            "Amortization dates must be strictly increasing: " + prevDate + " then " + step.paymentDate());
                }
                prevDate = step.paymentDate();
                sum = sum.add(step.principalAmount());
            }
            if (sum.compareTo(faceValue) != 0) {
                throw new InvalidTermSheetException(
                        ErrorCode.INVALID_AMORTIZATION_SCHEDULE,
                        "Sum of amortization principal (" + sum + ") must equal faceValue (" + faceValue + ")");
            }
            amortizationSchedule = copy;
        }
    }

    /**
     * Returns whether this term sheet defines an amortizing principal schedule.
     *
     * @return true if amortizing, false for bullet redemption
     */
    public boolean isAmortizing() {
        return !amortizationSchedule.isEmpty();
    }

    /**
     * Creates a new {@link Builder} with sensible convention defaults.
     *
     * @return term sheet builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Fluent builder for {@link TermSheet}.
     */
    public static final class Builder {
        private String instrumentId = "";
        private BigDecimal faceValue;
        private String currency = "INR";
        private BigDecimal couponRate = BigDecimal.ZERO;
        private LocalDate issueDate;
        private LocalDate datedDate;
        private LocalDate maturityDate;
        private LocalDate firstCouponDate;
        private LocalDate penultimateCouponDate;
        private Frequency frequency;
        private DayCountType dayCount;
        private BusinessDayConventionType businessDayConvention = BusinessDayConventionType.MODIFIED_FOLLOWING;
        private String calendarId = "WEEKEND_ONLY";
        private AccrualRule accrualRule = AccrualRule.UNADJUSTED;
        private CompoundingType yieldCompounding = CompoundingType.PERIODIC;
        private int settlementLagDays = 0;
        private int exCouponDays = 0;
        private List<AmortizationStep> amortizationSchedule = List.of();

        private Builder() {
        }

        public Builder instrumentId(String instrumentId) {
            this.instrumentId = instrumentId;
            return this;
        }

        public Builder faceValue(BigDecimal faceValue) {
            this.faceValue = faceValue;
            return this;
        }

        public Builder currency(String currency) {
            this.currency = currency;
            return this;
        }

        public Builder couponRate(BigDecimal couponRate) {
            this.couponRate = couponRate;
            return this;
        }

        public Builder issueDate(LocalDate issueDate) {
            this.issueDate = issueDate;
            return this;
        }

        public Builder datedDate(LocalDate datedDate) {
            this.datedDate = datedDate;
            return this;
        }

        public Builder maturityDate(LocalDate maturityDate) {
            this.maturityDate = maturityDate;
            return this;
        }

        public Builder firstCouponDate(LocalDate firstCouponDate) {
            this.firstCouponDate = firstCouponDate;
            return this;
        }

        public Builder penultimateCouponDate(LocalDate penultimateCouponDate) {
            this.penultimateCouponDate = penultimateCouponDate;
            return this;
        }

        public Builder frequency(Frequency frequency) {
            this.frequency = frequency;
            return this;
        }

        public Builder dayCount(DayCountType dayCount) {
            this.dayCount = dayCount;
            return this;
        }

        public Builder businessDayConvention(BusinessDayConventionType businessDayConvention) {
            this.businessDayConvention = businessDayConvention;
            return this;
        }

        public Builder calendarId(String calendarId) {
            this.calendarId = calendarId;
            return this;
        }

        public Builder accrualRule(AccrualRule accrualRule) {
            this.accrualRule = accrualRule;
            return this;
        }

        public Builder yieldCompounding(CompoundingType yieldCompounding) {
            this.yieldCompounding = yieldCompounding;
            return this;
        }

        public Builder settlementLagDays(int settlementLagDays) {
            this.settlementLagDays = settlementLagDays;
            return this;
        }

        public Builder exCouponDays(int exCouponDays) {
            this.exCouponDays = exCouponDays;
            return this;
        }

        public Builder amortizationSchedule(List<AmortizationStep> amortizationSchedule) {
            this.amortizationSchedule = amortizationSchedule;
            return this;
        }

        public TermSheet build() {
            return new TermSheet(
                    instrumentId,
                    faceValue,
                    currency,
                    couponRate,
                    issueDate,
                    datedDate,
                    maturityDate,
                    firstCouponDate,
                    penultimateCouponDate,
                    frequency,
                    dayCount,
                    businessDayConvention,
                    calendarId,
                    accrualRule,
                    yieldCompounding,
                    settlementLagDays,
                    exCouponDays,
                    amortizationSchedule);
        }
    }
}
