package com.bondengine.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DomainValidationTest {

    private static TermSheet.Builder validBuilder() {
        return TermSheet.builder()
                .instrumentId("TEST-BOND-01")
                .faceValue(new BigDecimal("1000.00"))
                .currency("inr")
                .couponRate(new BigDecimal("0.0725"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2030, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("IN_SAMPLE");
    }

    @Test
    void buildsValidTermSheetAndBond() {
        TermSheet ts = validBuilder().build();
        Bond bond = Bond.of(ts);

        assertThat(ts.currency()).isEqualTo("INR");
        assertThat(ts.datedDate()).isEqualTo(ts.issueDate());
        assertThat(ts.isAmortizing()).isFalse();
        assertThat(bond.calendar().id()).isEqualTo("IN_SAMPLE");
    }

    @Test
    void rejectsNonPositiveFaceValue() {
        assertThatThrownBy(() -> validBuilder().faceValue(BigDecimal.ZERO).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_FACE_VALUE);

        assertThatThrownBy(() -> validBuilder().faceValue(new BigDecimal("-100")).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_FACE_VALUE);
    }

    @Test
    void rejectsNegativeCouponOrPositiveCouponOnZeroFrequency() {
        assertThatThrownBy(() -> validBuilder().couponRate(new BigDecimal("-0.01")).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_COUPON_RATE);

        assertThatThrownBy(() -> validBuilder().frequency(Frequency.ZERO).couponRate(new BigDecimal("0.05")).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_COUPON_RATE);
    }

    @Test
    void rejectsInvalidDateRangesAndStubs() {
        assertThatThrownBy(() -> validBuilder()
                .issueDate(LocalDate.of(2030, 1, 15))
                .maturityDate(LocalDate.of(2030, 1, 15))
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_DATE_RANGE);

        assertThatThrownBy(() -> validBuilder()
                .firstCouponDate(LocalDate.of(2025, 1, 15))
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STUB_DATES);

        assertThatThrownBy(() -> validBuilder()
                .firstCouponDate(LocalDate.of(2026, 1, 15))
                .penultimateCouponDate(LocalDate.of(2025, 7, 15))
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STUB_DATES);
    }

    @Test
    void validatesAmortizationScheduleInvariants() {
        TermSheet validAmort = validBuilder()
                .amortizationSchedule(List.of(
                        new AmortizationStep(LocalDate.of(2028, 1, 15), new BigDecimal("400.00")),
                        new AmortizationStep(LocalDate.of(2030, 1, 15), new BigDecimal("600.00"))))
                .build();
        assertThat(validAmort.isAmortizing()).isTrue();

        assertThatThrownBy(() -> validBuilder()
                .amortizationSchedule(List.of(
                        new AmortizationStep(LocalDate.of(2028, 1, 15), new BigDecimal("400.00")),
                        new AmortizationStep(LocalDate.of(2030, 1, 15), new BigDecimal("500.00"))))
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_AMORTIZATION_SCHEDULE);

        assertThatThrownBy(() -> validBuilder()
                .amortizationSchedule(List.of(
                        new AmortizationStep(LocalDate.of(2029, 1, 15), new BigDecimal("500.00")),
                        new AmortizationStep(LocalDate.of(2028, 1, 15), new BigDecimal("500.00"))))
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_AMORTIZATION_SCHEDULE);
    }

    @Test
    void rejectsNegativeSettlementLagAndExCouponDays() {
        assertThatThrownBy(() -> validBuilder().settlementLagDays(-1).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_SETTLEMENT_LAG);

        assertThatThrownBy(() -> validBuilder().exCouponDays(-2).build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_EX_COUPON_DAYS);
    }

    @Test
    void validatesMoneyYieldAndCashFlowRecords() {
        Money m1 = new Money(new BigDecimal("100.12345"), "usd");
        Money m2 = new Money(new BigDecimal("25.00"), "USD");
        assertThat(m1.plus(m2).amount()).isEqualByComparingTo("125.12345");
        assertThat(m1.rounded(2).amount()).isEqualByComparingTo("100.12");

        Money inr = Money.zero("INR");
        assertThatThrownBy(() -> m1.plus(inr))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_MONEY);

        Yield periodic = Yield.periodic(new BigDecimal("0.065"), Frequency.SEMI_ANNUAL);
        assertThat(periodic.compounding()).isEqualTo(CompoundingType.PERIODIC);

        assertThatThrownBy(() -> new Yield(new BigDecimal("0.05"), CompoundingType.PERIODIC, Frequency.ZERO))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_YIELD);

        assertThatThrownBy(() -> new Yield(new BigDecimal("-2.5"), CompoundingType.PERIODIC, Frequency.SEMI_ANNUAL))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_YIELD);

        CashFlow cf = new CashFlow(
                LocalDate.of(2025, 1, 15),
                LocalDate.of(2025, 7, 15),
                LocalDate.of(2025, 7, 15),
                new BigDecimal("35.00"),
                BigDecimal.ZERO,
                new BigDecimal("1000.00"));
        assertThat(cf.totalAmount()).isEqualByComparingTo("35.00");

        assertThatThrownBy(() -> new CashFlow(
                LocalDate.of(2025, 7, 15),
                LocalDate.of(2025, 1, 15),
                LocalDate.of(2025, 7, 15),
                BigDecimal.TEN,
                BigDecimal.ZERO,
                BigDecimal.TEN))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_CASH_FLOW);
    }
}
