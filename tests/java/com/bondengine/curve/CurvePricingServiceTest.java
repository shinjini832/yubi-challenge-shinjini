package com.bondengine.curve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidMarketDataException;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CurvePricingServiceTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private PricingService pricingService;
    private CurvePricingService curvePricingService;

    @BeforeEach
    void setUp() {
        ScheduleService scheduleService = new ScheduleService();
        pricingService = new PricingService(scheduleService);
        curvePricingService = new CurvePricingService(scheduleService);
    }

    private static TermSheet sampleBond() {
        return TermSheet.builder()
                .instrumentId("CURVE-BOND-01")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.07"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2030, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_365_FIXED)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("WEEKEND_ONLY")
                .build();
    }

    @Test
    void flatCurveReproducesFlatYieldPricingAcrossAllInterpolators() {
        TermSheet bond = sampleBond();
        LocalDate settle = LocalDate.of(2025, 4, 10);
        BigDecimal flatYield = new BigDecimal("0.0625");

        PricingResult flatCont = pricingService.price(
                bond, settle, new Yield(flatYield, CompoundingType.CONTINUOUS, Frequency.ANNUAL));
        PricingResult flatSemi = pricingService.price(
                bond, settle, new Yield(flatYield, CompoundingType.PERIODIC, Frequency.SEMI_ANNUAL));

        for (InterpolationType interp : InterpolationType.values()) {
            MarketData contData = MarketData.builder()
                    .valuationDate(settle)
                    .dayCount(DayCountType.ACT_365_FIXED)
                    .quoteType(CurveQuoteType.ZERO_RATE)
                    .compounding(CompoundingType.CONTINUOUS)
                    .compoundingFrequency(Frequency.ANNUAL)
                    .interpolation(interp)
                    .extrapolation(ExtrapolationPolicy.FLAT)
                    .pillars(List.of(
                            CurvePillar.ofTenor(0.5, 0.0625),
                            CurvePillar.ofTenor(2.0, 0.0625),
                            CurvePillar.ofTenor(10.0, 0.0625)))
                    .build();
            ZeroCurve contCurve = ZeroCurve.fromMarketData(contData);
            CurvePricingResult contRes = curvePricingService.price(bond, settle, contCurve);
            assertThat(contRes.cleanPrice()).isEqualByComparingTo(flatCont.cleanPrice());
            assertThat(contRes.dirtyPrice()).isEqualByComparingTo(flatCont.dirtyPrice());
            assertThat(contRes.accruedInterest()).isEqualByComparingTo(flatCont.accruedInterest());

            MarketData semiData = MarketData.builder()
                    .valuationDate(settle)
                    .dayCount(DayCountType.ACT_365_FIXED)
                    .quoteType(CurveQuoteType.ZERO_RATE)
                    .compounding(CompoundingType.PERIODIC)
                    .compoundingFrequency(Frequency.SEMI_ANNUAL)
                    .interpolation(interp)
                    .extrapolation(ExtrapolationPolicy.FLAT)
                    .pillars(List.of(
                            CurvePillar.ofTenor(0.5, 0.0625),
                            CurvePillar.ofTenor(2.0, 0.0625),
                            CurvePillar.ofTenor(10.0, 0.0625)))
                    .build();
            ZeroCurve semiCurve = ZeroCurve.fromMarketData(semiData);
            CurvePricingResult semiRes = curvePricingService.price(bond, settle, semiCurve);
            assertThat(semiRes.cleanPrice()).isEqualByComparingTo(flatSemi.cleanPrice());
            assertThat(semiRes.dirtyPrice()).isEqualByComparingTo(flatSemi.dirtyPrice());
        }
    }

    @Test
    void matchesQuantLibGoldenCurvePricingAndZSpread() throws IOException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/curve_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors).isNotNull();
            assertThat(vectors.size()).isEqualTo(2);

            TermSheet ts = sampleBond();
            Bond bond = Bond.of(ts);

            for (JsonNode entry : vectors) {
                LocalDate valDate = LocalDate.parse(entry.get("valuationDate").asText());
                LocalDate settle = LocalDate.parse(entry.get("settlementDate").asText());
                InterpolationType interp = InterpolationType.valueOf(entry.get("interpolation").asText());
                CurveQuoteType quoteType = CurveQuoteType.valueOf(entry.get("quoteType").asText());

                JsonNode dates = entry.get("pillarDates");
                JsonNode values = quoteType == CurveQuoteType.ZERO_RATE
                        ? entry.get("zeroRates")
                        : entry.get("discountFactors");

                List<CurvePillar> pillars = new ArrayList<>();
                for (int i = 0; i < dates.size(); i++) {
                    pillars.add(CurvePillar.ofDate(
                            LocalDate.parse(dates.get(i).asText()),
                            values.get(i).asDouble()));
                }

                ZeroCurve curve = ZeroCurve.fromMarketData(MarketData.builder()
                        .valuationDate(valDate)
                        .dayCount(DayCountType.ACT_365_FIXED)
                        .quoteType(quoteType)
                        .compounding(CompoundingType.CONTINUOUS)
                        .interpolation(interp)
                        .extrapolation(ExtrapolationPolicy.FLAT)
                        .pillars(pillars)
                        .build());

                CurvePricingResult priced = curvePricingService.price(ts, settle, curve);
                assertThat(priced.cleanPrice().doubleValue())
                        .as("%s cleanPrice", interp)
                        .isCloseTo(entry.get("cleanPrice").asDouble(), within(1e-8));
                assertThat(priced.dirtyPrice().doubleValue())
                        .as("%s dirtyPrice", interp)
                        .isCloseTo(entry.get("dirtyPrice").asDouble(), within(1e-8));
                assertThat(priced.cleanPrice().add(priced.accruedInterest())).isEqualTo(priced.dirtyPrice());

                // Z-spread = 0 at curve price
                BigDecimal zeroZ = curvePricingService.zSpread(ts, settle, curve, priced.cleanPrice());
                assertThat(zeroZ.doubleValue()).isCloseTo(0.0, within(1e-10));

                // Z-spread vs QuantLib for continuous and semi-annual spread compounding
                BigDecimal marketClean = new BigDecimal(entry.get("marketCleanPrice").asText());
                BigDecimal zCont = curvePricingService.zSpread(
                        bond, settle, curve, marketClean, CompoundingType.CONTINUOUS, Frequency.ANNUAL);
                BigDecimal zSemi = curvePricingService.zSpread(
                        bond, settle, curve, marketClean, CompoundingType.PERIODIC, Frequency.SEMI_ANNUAL);

                assertThat(zCont.doubleValue())
                        .as("%s zCont", interp)
                        .isCloseTo(entry.get("zSpreadContinuous").asDouble(), within(1e-8));
                assertThat(zSemi.doubleValue())
                        .as("%s zSemi", interp)
                        .isCloseTo(entry.get("zSpreadSemiAnnual").asDouble(), within(1e-8));

                // Round-trip reprice with solved Z-spread
                CurvePricingResult repriced = curvePricingService.priceWithZSpread(
                        bond, settle, curve, zCont, CompoundingType.CONTINUOUS, Frequency.ANNUAL);
                assertThat(repriced.cleanPrice().doubleValue())
                        .isCloseTo(marketClean.doubleValue(), within(1e-8));
            }
        }
    }

    @Test
    void bootstrapsCurveFromParInstrumentsAndRepricesToPar() {
        LocalDate valDate = LocalDate.of(2025, 1, 15);
        List<ParInstrument> instruments = List.of(
                new ParInstrument(LocalDate.of(2025, 7, 15), new BigDecimal("0.050"), Frequency.ZERO, DayCountType.ACT_365_FIXED),
                new ParInstrument(LocalDate.of(2026, 1, 15), new BigDecimal("0.054"), Frequency.SEMI_ANNUAL, DayCountType.ACT_365_FIXED),
                new ParInstrument(LocalDate.of(2027, 1, 15), new BigDecimal("0.058"), Frequency.SEMI_ANNUAL, DayCountType.ACT_365_FIXED),
                new ParInstrument(LocalDate.of(2030, 1, 15), new BigDecimal("0.063"), Frequency.SEMI_ANNUAL, DayCountType.ACT_365_FIXED));

        ZeroCurve bootstrapped = CurveBootstrapper.bootstrap(
                valDate,
                instruments,
                DayCountType.ACT_365_FIXED,
                InterpolationType.MONOTONE_CUBIC_ZERO,
                ExtrapolationPolicy.FLAT);

        // Every coupon-bearing par bond must reprice to 100.00 off the bootstrapped curve
        for (ParInstrument inst : instruments) {
            if (inst.frequency() == Frequency.ZERO) {
                double t = inst.dayCount() == DayCountType.ACT_365_FIXED
                        ? 181.0 / 365.0
                        : 0.5;
                double df = bootstrapped.discountFactor(inst.maturityDate());
                assertThat(df * (1.0 + inst.parRate().doubleValue() * t)).isCloseTo(1.0, within(1e-6));
                continue;
            }
            TermSheet parBond = TermSheet.builder()
                    .instrumentId("VERIFY-" + inst.maturityDate())
                    .faceValue(new BigDecimal("100.00"))
                    .currency("USD")
                    .couponRate(inst.parRate())
                    .issueDate(valDate)
                    .maturityDate(inst.maturityDate())
                    .frequency(inst.frequency())
                    .dayCount(inst.dayCount())
                    .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                    .calendarId("WEEKEND_ONLY")
                    .build();
            CurvePricingResult res = curvePricingService.price(parBond, valDate, bootstrapped);
            assertThat(res.cleanPrice().doubleValue()).isCloseTo(100.0, within(1e-7));
        }

        // Monotone cubic preserves increasing zero rates without overshoot
        assertThat(bootstrapped.zeroRate(1.5)).isBetween(
                bootstrapped.zeroRate(1.0), bootstrapped.zeroRate(2.0));
    }

    @Test
    void rejectsInvalidMarketDataWithClearErrorCodes() {
        LocalDate valDate = LocalDate.of(2025, 4, 10);

        // Duplicate or unsorted tenors
        assertThatThrownBy(() -> ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .pillars(List.of(CurvePillar.ofTenor(1.0, 0.05), CurvePillar.ofTenor(1.0, 0.055)))
                .build()))
                .isInstanceOf(InvalidMarketDataException.class)
                .extracting(ex -> ((InvalidMarketDataException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_MARKET_DATA);

        assertThatThrownBy(() -> ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .pillars(List.of(CurvePillar.ofTenor(2.0, 0.05), CurvePillar.ofTenor(1.0, 0.055)))
                .build()))
                .isInstanceOf(InvalidMarketDataException.class)
                .extracting(ex -> ((InvalidMarketDataException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_MARKET_DATA);

        // Non-positive discount factor
        assertThatThrownBy(() -> ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .quoteType(CurveQuoteType.DISCOUNT_FACTOR)
                .pillars(List.of(CurvePillar.ofTenor(1.0, 0.0)))
                .build()))
                .isInstanceOf(InvalidMarketDataException.class)
                .extracting(ex -> ((InvalidMarketDataException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_MARKET_DATA);

        // Non-monotonic DF: reject vs warn
        List<CurvePillar> nonMono = List.of(
                CurvePillar.ofTenor(1.0, 0.95),
                CurvePillar.ofTenor(2.0, 0.96));
        assertThatThrownBy(() -> ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .quoteType(CurveQuoteType.DISCOUNT_FACTOR)
                .rejectNonMonotonicDf(true)
                .pillars(nonMono)
                .build()))
                .isInstanceOf(InvalidMarketDataException.class);

        ZeroCurve warned = ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .quoteType(CurveQuoteType.DISCOUNT_FACTOR)
                .rejectNonMonotonicDf(false)
                .pillars(nonMono)
                .build());
        assertThat(warned.warnings()).hasSize(1);

        // Stale quoteDate relative to valuationDate (deterministic, no system clock)
        assertThatThrownBy(() -> MarketData.builder()
                .valuationDate(valDate)
                .quoteDate(valDate.minusDays(5))
                .maxStaleDays(2)
                .pillars(List.of(CurvePillar.ofTenor(1.0, 0.05)))
                .build())
                .isInstanceOf(InvalidMarketDataException.class);

        // Extrapolation policy ERROR rejects out-of-range tenor
        ZeroCurve strictRange = ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(valDate)
                .extrapolation(ExtrapolationPolicy.ERROR)
                .pillars(List.of(CurvePillar.ofTenor(1.0, 0.05), CurvePillar.ofTenor(3.0, 0.06)))
                .build());
        assertThatThrownBy(() -> strictRange.discountFactor(5.0))
                .isInstanceOf(InvalidMarketDataException.class);
        assertThatThrownBy(() -> strictRange.discountFactor(0.5))
                .isInstanceOf(InvalidMarketDataException.class);
    }
}
