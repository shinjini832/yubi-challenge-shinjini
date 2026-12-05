package com.bondengine.elasticity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.common.ElasticityException;
import com.bondengine.common.ErrorCode;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.TermSheet;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ElasticityServiceTest {

    private PricingService pricingService;
    private ElasticityService elasticityService;

    @BeforeEach
    void setUp() {
        pricingService = new PricingService(new ScheduleService());
        elasticityService = new ElasticityService(pricingService);
    }

    private static TermSheet sampleBond() {
        return TermSheet.builder()
                .instrumentId("ELAST-BOND-01")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.07"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2035, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("WEEKEND_ONLY")
                .build();
    }

    @Test
    void priceYieldElasticityMatchesFiniteDifferences() {
        TermSheet ts = sampleBond();
        LocalDate settle = LocalDate.of(2025, 4, 10);
        BigDecimal y = new BigDecimal("0.065");
        BigDecimal dy = new BigDecimal("0.0001");

        PricingResult mid = pricingService.price(ts, settle, y);
        PricingResult up = pricingService.price(ts, settle, y.add(dy));
        PricingResult down = pricingService.price(ts, settle, y.subtract(dy));

        PriceYieldElasticity analytic = elasticityService.priceYieldElasticity(mid);
        double fdElasticity = ((up.dirtyPrice().doubleValue() - down.dirtyPrice().doubleValue())
                / (2.0 * mid.dirtyPrice().doubleValue()))
                / (dy.doubleValue() / y.doubleValue());

        assertThat(analytic.elasticity().doubleValue()).isCloseTo(fdElasticity, within(1e-5));
        assertThat(analytic.elasticity().signum()).isNegative();
    }

    @Test
    void studentTCriticalValuesMatchReferenceTables() {
        assertThat(StudentTDistribution.twoTailed95CriticalValue(1)).isCloseTo(12.706204736, within(1e-7));
        assertThat(StudentTDistribution.twoTailed95CriticalValue(2)).isCloseTo(4.302652730, within(1e-7));
        assertThat(StudentTDistribution.twoTailed95CriticalValue(8)).isCloseTo(2.306004135, within(1e-7));
        assertThat(StudentTDistribution.twoTailed95CriticalValue(1000)).isCloseTo(1.962339081, within(1e-6));
    }

    @Test
    void recoversKnownElasticityFromSeededSyntheticDemandCurveWithinConfidenceInterval() {
        double trueA = 14.0;
        double trueElasticity = -1.85;
        Random rng = new Random(20261205L);

        List<DemandBid> bids = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            double price = 95.0 + i * 0.5;
            double noise = rng.nextGaussian() * 0.015;
            double quantity = Math.exp(trueA + trueElasticity * Math.log(price) + noise);
            bids.add(DemandBid.ofPrice(
                    BigDecimal.valueOf(price),
                    BigDecimal.valueOf(quantity)));
        }

        DemandElasticityResult result = elasticityService.fitDemandCurve(bids);
        assertThat(result.reliable()).isTrue();
        assertThat(result.unreliableReason()).isNull();
        assertThat(result.sampleCount()).isEqualTo(25);
        assertThat(result.rSquared().doubleValue()).isGreaterThan(0.95);
        assertThat(result.elasticity().doubleValue())
                .isBetween(result.confidenceIntervalLower().doubleValue(),
                        result.confidenceIntervalUpper().doubleValue());
        assertThat(trueElasticity)
                .isBetween(result.confidenceIntervalLower().doubleValue(),
                        result.confidenceIntervalUpper().doubleValue());
        assertThat(result.arcElasticities()).hasSize(24);

        // Input order must not change deterministic fitted results
        List<DemandBid> shuffled = new ArrayList<>(bids);
        Collections.shuffle(shuffled, new Random(99L));
        assertThat(elasticityService.fitDemandCurve(shuffled)).isEqualTo(result);

        // Clearing price solves fitted demand curve accurately
        BigDecimal targetQty = new BigDecimal("220.00");
        BigDecimal clearingPrice = elasticityService.suggestClearingPrice(result, targetQty);
        double impliedQ = Math.exp(result.intercept().doubleValue()
                + result.elasticity().doubleValue() * Math.log(clearingPrice.doubleValue()));
        assertThat(impliedQ).isCloseTo(targetQty.doubleValue(), within(1e-4));
    }

    @Test
    void convertsYieldQuotedBidsAndDetectsUnitElasticityRevenuePeak() {
        TermSheet ts = sampleBond();
        LocalDate settle = LocalDate.of(2025, 4, 10);

        List<DemandBid> yieldBids = List.of(
                DemandBid.ofYield(new BigDecimal("0.080"), new BigDecimal("500")),
                DemandBid.ofYield(new BigDecimal("0.075"), new BigDecimal("480")),
                DemandBid.ofYield(new BigDecimal("0.070"), new BigDecimal("440")),
                DemandBid.ofYield(new BigDecimal("0.065"), new BigDecimal("350")),
                DemandBid.ofYield(new BigDecimal("0.060"), new BigDecimal("240")));

        DemandElasticityResult result = elasticityService.fitDemandCurve(
                ts, settle, yieldBids, DemandElasticityConfig.DEFAULT);
        assertThat(result.reliable()).isTrue();
        assertThat(result.elasticity().signum()).isNegative();
        assertThat(result.revenueMaximizingPrice()).isNotNull();
    }

    @Test
    void rejectsDegenerateAndUnreliableDemandInputsWithClearErrors() {
        // Zero quantity rejected at DemandBid construction
        assertThatThrownBy(() -> DemandBid.ofPrice(new BigDecimal("100"), BigDecimal.ZERO))
                .isInstanceOf(ElasticityException.class)
                .extracting(ex -> ((ElasticityException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ELASTICITY_INPUT);

        // Single point rejected
        assertThatThrownBy(() -> elasticityService.fitDemandCurve(
                List.of(DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("10")))))
                .isInstanceOf(ElasticityException.class)
                .extracting(ex -> ((ElasticityException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ELASTICITY_INPUT);

        // All equal prices rejected
        assertThatThrownBy(() -> elasticityService.fitDemandCurve(List.of(
                DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("10")),
                DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("20")),
                DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("30")))))
                .isInstanceOf(ElasticityException.class)
                .extracting(ex -> ((ElasticityException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_ELASTICITY_INPUT);

        // Upward-sloping (non-negative slope) flagged unreliable and guarded on clearing price
        DemandElasticityResult upward = elasticityService.fitDemandCurve(List.of(
                DemandBid.ofPrice(new BigDecimal("98"), new BigDecimal("100")),
                DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("120")),
                DemandBid.ofPrice(new BigDecimal("102"), new BigDecimal("150"))));
        assertThat(upward.reliable()).isFalse();
        assertThat(upward.unreliableReason()).contains("Non-negative elasticity");
        assertThatThrownBy(() -> elasticityService.suggestClearingPrice(upward, new BigDecimal("110")))
                .isInstanceOf(ElasticityException.class)
                .extracting(ex -> ((ElasticityException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNRELIABLE_ELASTICITY_FIT);

        // Low R^2 flagged unreliable and guarded
        DemandElasticityResult noisy = elasticityService.fitDemandCurve(
                List.of(
                        DemandBid.ofPrice(new BigDecimal("98"), new BigDecimal("200")),
                        DemandBid.ofPrice(new BigDecimal("99"), new BigDecimal("50")),
                        DemandBid.ofPrice(new BigDecimal("100"), new BigDecimal("190")),
                        DemandBid.ofPrice(new BigDecimal("101"), new BigDecimal("40"))),
                new DemandElasticityConfig(3, 0.80, true));
        assertThat(noisy.reliable()).isFalse();
        assertThat(noisy.unreliableReason()).contains("R^2");
        assertThatThrownBy(() -> elasticityService.suggestClearingPrice(noisy, new BigDecimal("100")))
                .isInstanceOf(ElasticityException.class)
                .extracting(ex -> ((ElasticityException) ex).getErrorCode())
                .isEqualTo(ErrorCode.UNRELIABLE_ELASTICITY_FIT);
    }
}
