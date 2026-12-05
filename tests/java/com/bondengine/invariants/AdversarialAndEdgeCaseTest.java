package com.bondengine.invariants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.api.ApiProperties;
import com.bondengine.api.BondPricingController;
import com.bondengine.api.dto.BatchPriceRequest;
import com.bondengine.api.dto.BatchPriceResponse;
import com.bondengine.api.dto.PriceRequest;
import com.bondengine.api.dto.TermSheetDto;
import com.bondengine.api.dto.YieldDto;
import com.bondengine.calendar.ConfigurableHolidayCalendar;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.curve.CurvePillar;
import com.bondengine.curve.CurvePricingService;
import com.bondengine.curve.MarketData;
import com.bondengine.curve.ZeroCurve;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.elasticity.ElasticityService;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AdversarialAndEdgeCaseTest {

    private final ScheduleService scheduleService = new ScheduleService();
    private final PricingService pricingService = new PricingService(scheduleService);
    private final CurvePricingService curvePricingService = new CurvePricingService(scheduleService);
    private final ElasticityService elasticityService = new ElasticityService(pricingService);

    @Test
    void handlesFeb29IssueAndMaturityAndJan31MonthEndRolls() {
        TermSheet leapToLeap = TermSheet.builder()
                .instrumentId("FEB29-ISSUE-MAT")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.05"))
                .issueDate(LocalDate.of(2024, 2, 29))
                .maturityDate(LocalDate.of(2028, 2, 29))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ISDA)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        List<CashFlow> leapFlows = scheduleService.generate(leapToLeap);
        assertThat(leapFlows).hasSize(8);
        assertThat(leapFlows.get(leapFlows.size() - 1).paymentDate()).isEqualTo(LocalDate.of(2028, 2, 29));
        PricingResult leapPriced = pricingService.price(leapToLeap, LocalDate.of(2024, 2, 29), new BigDecimal("0.05"));
        assertThat(leapPriced.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);

        TermSheet jan31Monthly = TermSheet.builder()
                .instrumentId("JAN31-MONTHLY")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.06"))
                .issueDate(LocalDate.of(2025, 1, 31))
                .maturityDate(LocalDate.of(2025, 5, 31))
                .frequency(Frequency.MONTHLY)
                .dayCount(DayCountType.THIRTY_360_US)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();
        List<CashFlow> monthly = scheduleService.generate(jan31Monthly);
        assertThat(monthly).extracting(CashFlow::accrualEnd)
                .containsExactly(
                        LocalDate.of(2025, 2, 28),
                        LocalDate.of(2025, 3, 31),
                        LocalDate.of(2025, 4, 30),
                        LocalDate.of(2025, 5, 31));
    }

    @Test
    void handlesYearEndHolidayCouponAdjustment() {
        ConfigurableHolidayCalendar yearEndCal = new ConfigurableHolidayCalendar(
                "YEAR_END_CAL",
                EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                Set.of(LocalDate.of(2025, 12, 31)));

        TermSheet ts = TermSheet.builder()
                .instrumentId("YEAR-END-HOLIDAY")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.05"))
                .issueDate(LocalDate.of(2024, 12, 31))
                .maturityDate(LocalDate.of(2026, 12, 31))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("YEAR_END_CAL")
                .build();

        // 2025-12-31 (Wed) is a holiday; FOLLOWING moves to Jan 1 2026 (next month), so MODIFIED_FOLLOWING rolls back to 2025-12-30!
        List<CashFlow> flows = scheduleService.generate(new Bond(ts, yearEndCal));
        assertThat(flows.get(0).paymentDate()).isEqualTo(LocalDate.of(2025, 12, 30));
    }

    @Test
    void handlesVeryShortOneDayStubAndVeryLargeFaceValueAndPriceNearZero() {
        // 1-day stub: issue 2025-01-14 -> firstCoupon 2025-01-15 -> maturity 2027-01-15
        TermSheet oneDayStub = TermSheet.builder()
                .instrumentId("ONE-DAY-STUB")
                .faceValue(new BigDecimal("1000000000000.00")) // 1e12 face value!
                .currency("USD")
                .couponRate(new BigDecimal("0.05"))
                .issueDate(LocalDate.of(2025, 1, 14))
                .maturityDate(LocalDate.of(2027, 1, 15))
                .firstCouponDate(LocalDate.of(2025, 1, 15))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        List<CashFlow> flows = scheduleService.generate(oneDayStub);
        assertThat(flows).hasSize(3);
        assertThat(flows.get(0).accrualStart()).isEqualTo(LocalDate.of(2025, 1, 14));
        assertThat(flows.get(0).accrualEnd()).isEqualTo(LocalDate.of(2025, 1, 15));

        PricingResult trillionResult = pricingService.price(
                oneDayStub, LocalDate.of(2025, 1, 14), new BigDecimal("0.05"));
        assertThat(trillionResult.cleanPrice().doubleValue())
                .isCloseTo(1_000_000_000_000.0, within(1e7));
        Yield trillionRoundTrip = pricingService.yield(
                oneDayStub, LocalDate.of(2025, 1, 14), trillionResult.cleanPrice());
        assertThat(trillionRoundTrip.rate().doubleValue()).isCloseTo(0.05, within(1e-10));

        // Price near zero (0.0001 on 100 face) converges in solver
        TermSheet standard = TermSheet.builder()
                .instrumentId("NEAR-ZERO-PRICE")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.05"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2035, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        BigDecimal nearZeroClean = new BigDecimal("0.0001");
        Yield solved = pricingService.yield(standard, LocalDate.of(2025, 1, 15), nearZeroClean);
        PricingResult repriced = pricingService.price(standard, LocalDate.of(2025, 1, 15), solved);
        assertThat(repriced.cleanPrice().doubleValue()).isCloseTo(0.0001, within(1e-6));
    }

    @Test
    void rejectsMaturityBeforeIssueNegativeCouponSettlementAfterMaturityAndBadCurves() {
        assertThatThrownBy(() -> TermSheet.builder()
                .faceValue(BigDecimal.TEN)
                .currency("USD")
                .couponRate(BigDecimal.ZERO)
                .issueDate(LocalDate.of(2026, 1, 1))
                .maturityDate(LocalDate.of(2025, 1, 1))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_DATE_RANGE);

        assertThatThrownBy(() -> TermSheet.builder()
                .faceValue(BigDecimal.TEN)
                .currency("USD")
                .couponRate(new BigDecimal("-0.02"))
                .issueDate(LocalDate.of(2025, 1, 1))
                .maturityDate(LocalDate.of(2026, 1, 1))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build())
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_COUPON_RATE);

        TermSheet valid = TermSheet.builder()
                .faceValue(new BigDecimal("100"))
                .currency("USD")
                .couponRate(BigDecimal.ZERO)
                .issueDate(LocalDate.of(2025, 1, 1))
                .maturityDate(LocalDate.of(2026, 1, 1))
                .frequency(Frequency.ZERO)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        assertThatThrownBy(() -> pricingService.price(valid, LocalDate.of(2026, 2, 1), new BigDecimal("0.05")))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_DATE_RANGE);

        assertThatThrownBy(() -> pricingService.yield(valid, LocalDate.of(2025, 6, 1), BigDecimal.ZERO))
                .isInstanceOf(YieldNotFoundException.class);

        assertThatThrownBy(() -> ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(LocalDate.of(2025, 1, 1))
                .pillars(List.of(CurvePillar.ofTenor(2.0, 0.05), CurvePillar.ofTenor(1.0, 0.04)))
                .build()))
                .isInstanceOf(InvalidMarketDataException.class);
    }

    @Test
    void processes100kItemBatchPreservingOrder() {
        ApiProperties props = new ApiProperties();
        props.setMaxBatchSize(100_000);
        BondPricingController controller = new BondPricingController(
                scheduleService,
                pricingService,
                curvePricingService,
                elasticityService,
                props,
                Validation.buildDefaultValidatorFactory().getValidator());

        int n = 100_000;
        List<PriceRequest> requests = new ArrayList<>(n);
        TermSheetDto baseDto = new TermSheetDto(
                "BATCH-100K",
                new BigDecimal("100.00"),
                "USD",
                new BigDecimal("0.05"),
                LocalDate.of(2025, 1, 15),
                null,
                LocalDate.of(2030, 1, 15),
                null,
                null,
                Frequency.SEMI_ANNUAL,
                DayCountType.THIRTY_360_US,
                BusinessDayConventionType.MODIFIED_FOLLOWING,
                "WEEKEND_ONLY",
                AccrualRule.UNADJUSTED,
                CompoundingType.PERIODIC,
                0,
                0,
                null);
        YieldDto yDto = new YieldDto(new BigDecimal("0.055"), CompoundingType.PERIODIC, Frequency.SEMI_ANNUAL);
        LocalDate settle = LocalDate.of(2025, 4, 10);

        for (int i = 0; i < n; i++) {
            requests.add(new PriceRequest(baseDto, settle, null, yDto, null, false));
        }

        BatchPriceResponse response = controller.priceBatch(new BatchPriceRequest(requests));
        assertThat(response.totalCount()).isEqualTo(n);
        assertThat(response.successCount()).isEqualTo(n);
        assertThat(response.failureCount()).isZero();
        assertThat(response.items().get(0).index()).isZero();
        assertThat(response.items().get(n - 1).index()).isEqualTo(n - 1);
    }
}
