package com.bondengine.pricing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;
import com.bondengine.common.YieldNotFoundException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AmortizationStep;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.schedule.ScheduleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PricingServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PricingService pricingService;

    @BeforeEach
    void setUp() {
        pricingService = new PricingService(new ScheduleService());
    }

    @Test
    void matchesAllQuantLibGoldenPricingAndRiskVectorsWithin1e8() throws IOException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/pricing_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors).isNotNull();
            assertThat(vectors.size()).isEqualTo(22);

            for (JsonNode entry : vectors) {
                TermSheet ts = TermSheet.builder()
                        .instrumentId(entry.get("label").asText())
                        .faceValue(new BigDecimal(entry.get("faceValue").asText()))
                        .currency("USD")
                        .couponRate(new BigDecimal(entry.get("couponRate").asText()))
                        .issueDate(LocalDate.parse(entry.get("issueDate").asText()))
                        .maturityDate(LocalDate.parse(entry.get("maturityDate").asText()))
                        .firstCouponDate(entry.get("firstCouponDate").isNull()
                                ? null : LocalDate.parse(entry.get("firstCouponDate").asText()))
                        .frequency(Frequency.valueOf(entry.get("frequency").asText()))
                        .dayCount(DayCountType.valueOf(entry.get("dayCount").asText()))
                        .businessDayConvention(BusinessDayConventionType.valueOf(entry.get("bdc").asText()))
                        .calendarId(entry.get("calendarId").asText())
                        .yieldCompounding(CompoundingType.valueOf(entry.get("compounding").asText()))
                        .build();

                LocalDate settle = LocalDate.parse(entry.get("settlementDate").asText());
                CompoundingType comp = CompoundingType.valueOf(entry.get("compounding").asText());
                Frequency yieldFreq = Frequency.valueOf(entry.get("yieldFreq").asText());
                BigDecimal yieldRate = new BigDecimal(entry.get("yieldRate").asText());
                Yield y = new Yield(yieldRate, comp, yieldFreq);

                PricingResult result = pricingService.price(ts, settle, y);
                String label = entry.get("calendarId").asText() + "/" + entry.get("label").asText();

                BigDecimal scaleTo100 = BigDecimal.valueOf(100.0 / ts.faceValue().doubleValue());
                double actualCleanPer100 = result.cleanPrice().multiply(scaleTo100).doubleValue();
                double actualDirtyPer100 = result.dirtyPrice().multiply(scaleTo100).doubleValue();
                double actualAccruedPer100 = result.accruedInterest().multiply(scaleTo100).doubleValue();

                double qlCleanPer100 = entry.get("cleanPrice").asDouble() * scaleTo100.doubleValue();
                double qlDirtyPer100 = entry.get("dirtyPrice").asDouble() * scaleTo100.doubleValue();
                double qlAccruedPer100 = entry.get("accruedInterest").asDouble() * scaleTo100.doubleValue();

                assertThat(actualCleanPer100).as("%s clean/100", label).isCloseTo(qlCleanPer100, within(1e-8));
                assertThat(actualDirtyPer100).as("%s dirty/100", label).isCloseTo(qlDirtyPer100, within(1e-8));
                assertThat(actualAccruedPer100).as("%s accrued/100", label).isCloseTo(qlAccruedPer100, within(1e-8));

                // Exact BigDecimal invariant: clean + accrued == dirty
                assertThat(result.cleanPrice().add(result.accruedInterest()))
                        .isEqualTo(result.dirtyPrice());

                if (!entry.get("macaulayDuration").isNull()) {
                    assertThat(result.macaulayDuration().doubleValue())
                            .as("%s macDur", label)
                            .isCloseTo(entry.get("macaulayDuration").asDouble(), within(1e-8));
                }
                assertThat(result.modifiedDuration().doubleValue())
                        .as("%s modDur", label)
                        .isCloseTo(entry.get("modifiedDuration").asDouble(), within(1e-8));
                assertThat(result.convexity().doubleValue())
                        .as("%s convexity", label)
                        .isCloseTo(entry.get("convexity").asDouble(), within(1e-8));

                // Yield solver round-trip from QuantLib clean price
                Yield solved = pricingService.yield(
                        Bond.of(ts),
                        settle,
                        BigDecimal.valueOf(entry.get("cleanPrice").asDouble()),
                        comp,
                        yieldFreq);
                assertThat(solved.rate().doubleValue())
                        .as("%s yield round-trip", label)
                        .isCloseTo(yieldRate.doubleValue(), within(1e-10));
            }
        }
    }

    @Test
    void parBondOnCouponDateEqualsFaceAndZeroAccrued() {
        TermSheet ts = TermSheet.builder()
                .instrumentId("PAR-01")
                .faceValue(new BigDecimal("1000.00"))
                .currency("INR")
                .couponRate(new BigDecimal("0.075"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2030, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.THIRTY_360_US)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        PricingResult result = pricingService.price(ts, LocalDate.of(2026, 7, 15), new BigDecimal("0.075"));
        assertThat(result.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.cleanPrice()).isEqualByComparingTo("1000.00");
        assertThat(result.dirtyPrice()).isEqualByComparingTo("1000.00");
        assertThat(result.conventions().dayCount()).isEqualTo(DayCountType.THIRTY_360_US);
        assertThat(result.conventions().couponFrequency()).isEqualTo(Frequency.SEMI_ANNUAL);
    }

    @Test
    void riskMeasuresMatchCentralFiniteDifferences() {
        TermSheet ts = TermSheet.builder()
                .instrumentId("RISK-01")
                .faceValue(new BigDecimal("1000.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.06"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2035, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("WEEKEND_ONLY")
                .build();

        LocalDate settle = LocalDate.of(2025, 4, 10);
        BigDecimal y = new BigDecimal("0.065");
        BigDecimal dy = new BigDecimal("0.0001"); // 1 bp

        PricingResult base = pricingService.price(ts, settle, y);
        PricingResult up = pricingService.price(ts, settle, y.add(dy));
        PricingResult down = pricingService.price(ts, settle, y.subtract(dy));

        double p0 = base.dirtyPrice().doubleValue();
        double pUp = up.dirtyPrice().doubleValue();
        double pDown = down.dirtyPrice().doubleValue();
        double h = dy.doubleValue();

        double fdModDur = -(pUp - pDown) / (2.0 * h * p0);
        double fdConv = (pUp - 2.0 * p0 + pDown) / (h * h * p0);
        double fdDv01 = (pDown - pUp) / 2.0;

        RiskMeasures risk = pricingService.risk(ts, settle, Yield.periodic(y, Frequency.SEMI_ANNUAL));
        assertThat(risk.modifiedDuration().doubleValue()).isCloseTo(fdModDur, within(1e-5));
        assertThat(risk.convexity().doubleValue()).isCloseTo(fdConv, within(1e-3));
        assertThat(risk.dv01().doubleValue()).isCloseTo(fdDv01, within(1e-5));
    }

    @Test
    void handlesExCouponWindowAndSettlementLagConfiguration() {
        TermSheet ts = TermSheet.builder()
                .instrumentId("EXCPN-01")
                .faceValue(new BigDecimal("100.00"))
                .currency("INR")
                .couponRate(new BigDecimal("0.08"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2027, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("IN_SAMPLE")
                .settlementLagDays(2)
                .exCouponDays(5)
                .build();

        // Trade date 2025-07-08 (Tue) + T+2 business days -> 2025-07-10 (Thu), which is within 5 business days of 2025-07-15
        LocalDate settle = pricingService.resolveSettlementDate(ts, LocalDate.of(2025, 7, 8));
        assertThat(settle).isEqualTo(LocalDate.of(2025, 7, 10));

        PricingResult exResult = pricingService.price(ts, settle, new BigDecimal("0.08"));
        // Ex-coupon accrued interest is negative rebate for remaining 5 days: -100 * 0.08 * (5 / 365)
        BigDecimal expectedAccrued = new BigDecimal("-100")
                .multiply(new BigDecimal("0.08"))
                .multiply(BigDecimal.valueOf(5.0 / 365.0))
                .setScale(8, RoundingMode.HALF_EVEN);
        assertThat(exResult.accruedInterest()).isEqualByComparingTo(expectedAccrued);
        assertThat(exResult.cleanPrice().add(exResult.accruedInterest())).isEqualTo(exResult.dirtyPrice());

        // Compare with 1 day earlier (2025-07-07 -> ex-coupon starts on 2025-07-08, 5 business days before 2025-07-15)
        PricingResult cumResult = pricingService.price(ts, LocalDate.of(2025, 7, 7), new BigDecimal("0.08"));
        assertThat(cumResult.accruedInterest().signum()).isPositive();
        assertThat(cumResult.cleanPrice().doubleValue()).isCloseTo(exResult.cleanPrice().doubleValue(), within(0.15));
    }

    @Test
    void handlesAmortizingBondsAndExtremeYieldsAnd100YearMaturity() {
        TermSheet amortizing = TermSheet.builder()
                .instrumentId("AMORT-PRICE")
                .faceValue(new BigDecimal("1000.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.08"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2028, 1, 15))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.THIRTY_360_US)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .amortizationSchedule(List.of(
                        new AmortizationStep(LocalDate.of(2026, 1, 15), new BigDecimal("300.00")),
                        new AmortizationStep(LocalDate.of(2027, 1, 15), new BigDecimal("300.00")),
                        new AmortizationStep(LocalDate.of(2028, 1, 15), new BigDecimal("400.00"))))
                .build();

        LocalDate settle = LocalDate.of(2025, 6, 15);
        PricingResult priced = pricingService.price(amortizing, settle, new BigDecimal("0.08"));
        Yield roundTrip = pricingService.yield(amortizing, settle, priced.cleanPrice());
        assertThat(roundTrip.rate().doubleValue()).isCloseTo(0.08, within(1e-10));

        // 100-year bond with extreme yields (-5% and 1000%)
        TermSheet century = TermSheet.builder()
                .instrumentId("CENTURY-100Y")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.04"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2125, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        PricingResult negYieldPrice = pricingService.price(century, LocalDate.of(2025, 3, 1), new BigDecimal("-0.05"));
        Yield solvedNeg = pricingService.yield(century, LocalDate.of(2025, 3, 1), negYieldPrice.cleanPrice());
        assertThat(solvedNeg.rate().doubleValue()).isCloseTo(-0.05, within(1e-10));

        PricingResult extremeYieldPrice = pricingService.price(century, LocalDate.of(2025, 3, 1), new BigDecimal("10.0"));
        Yield solvedExtreme = pricingService.yield(century, LocalDate.of(2025, 3, 1), extremeYieldPrice.cleanPrice());
        // At 1000% yield |dP/dy| ~ 0.1, so 8-decimal cleanPrice rounding (5e-9) maps to ~5e-8 on yield
        assertThat(solvedExtreme.rate().doubleValue()).isCloseTo(10.0, within(1e-7));
        assertThat(pricingService.price(century, LocalDate.of(2025, 3, 1), solvedExtreme).cleanPrice())
                .isEqualByComparingTo(extremeYieldPrice.cleanPrice());
    }

    @Test
    void throwsTypedExceptionsWhenNoBracketExistsOrSettlementInvalid() {
        TermSheet ts = TermSheet.builder()
                .instrumentId("ERR-01")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.05"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2028, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        assertThatThrownBy(() -> pricingService.yield(ts, LocalDate.of(2025, 4, 1), new BigDecimal("-10.00")))
                .isInstanceOf(YieldNotFoundException.class)
                .extracting(ex -> ((YieldNotFoundException) ex).getErrorCode())
                .isEqualTo(ErrorCode.YIELD_NOT_FOUND);

        assertThatThrownBy(() -> pricingService.price(ts, LocalDate.of(2028, 1, 15), new BigDecimal("0.05")))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_DATE_RANGE);

        assertThatThrownBy(() -> pricingService.price(ts, LocalDate.of(2024, 12, 31), new BigDecimal("0.05")))
                .isInstanceOf(InvalidTermSheetException.class)
                .extracting(ex -> ((InvalidTermSheetException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_DATE_RANGE);
    }
}
