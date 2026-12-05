package com.bondengine.invariants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.api.ApiProperties;
import com.bondengine.api.BondPricingController;
import com.bondengine.api.dto.BatchPriceItemResult;
import com.bondengine.api.dto.BatchPriceRequest;
import com.bondengine.api.dto.BatchPriceResponse;
import com.bondengine.api.dto.PriceRequest;
import com.bondengine.api.dto.TermSheetDto;
import com.bondengine.api.dto.YieldDto;
import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.calendar.HolidayCalendarRegistry;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingConvention;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountRegistry;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.curve.CurvePillar;
import com.bondengine.curve.CurvePricingResult;
import com.bondengine.curve.CurvePricingService;
import com.bondengine.curve.ExtrapolationPolicy;
import com.bondengine.curve.InterpolationType;
import com.bondengine.curve.MarketData;
import com.bondengine.curve.ZeroCurve;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.AmortizationStep;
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
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import net.jqwik.api.constraints.BigRange;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Scale;

class BondPricingInvariantsPropertyTest {

    private final ScheduleService scheduleService = new ScheduleService();
    private final PricingService pricingService = new PricingService(scheduleService);
    private final CurvePricingService curvePricingService = new CurvePricingService(scheduleService);
    private final ElasticityService elasticityService = new ElasticityService(pricingService);

    private record BondCase(TermSheet termSheet, LocalDate settlementDate) {
    }

    @Provide
    Arbitrary<BondCase> validCouponBonds() {
        Arbitrary<Integer> faceIdx = Arbitraries.integers().between(1, 20);
        Arbitrary<Integer> couponBps = Arbitraries.integers().between(50, 1200);
        Arbitrary<Integer> years = Arbitraries.integers().between(2, 20);
        Arbitrary<Frequency> freq = Arbitraries.of(
                Frequency.ANNUAL, Frequency.SEMI_ANNUAL, Frequency.QUARTERLY, Frequency.MONTHLY);
        Arbitrary<DayCountType> dc = Arbitraries.of(DayCountType.values());
        Arbitrary<BusinessDayConventionType> bdc = Arbitraries.of(BusinessDayConventionType.values());
        Arbitrary<String> cal = Arbitraries.of("WEEKEND_ONLY", "IN_SAMPLE");
        Arbitrary<Integer> settleOffsetDays = Arbitraries.integers().between(0, 300);

        return Combinators.combine(faceIdx, couponBps, years, freq, dc, bdc, cal, settleOffsetDays)
                .as((fMul, cBps, yrs, fr, dayCount, bdcType, calId, off) -> {
                    LocalDate issue = LocalDate.of(2025, 1, 15);
                    LocalDate maturity = issue.plusYears(yrs);
                    LocalDate settle = issue.plusDays(off);
                    TermSheet ts = TermSheet.builder()
                            .instrumentId("PROP-" + fMul + "-" + fr)
                            .faceValue(BigDecimal.valueOf(fMul * 100L))
                            .currency("USD")
                            .couponRate(BigDecimal.valueOf(cBps, 4))
                            .issueDate(issue)
                            .maturityDate(maturity)
                            .frequency(fr)
                            .dayCount(dayCount)
                            .businessDayConvention(bdcType)
                            .calendarId(calId)
                            .build();
                    return new BondCase(ts, settle);
                });
    }

    @Provide
    Arbitrary<BondCase> validZeroCouponBonds() {
        Arbitrary<Integer> faceIdx = Arbitraries.integers().between(1, 20);
        Arbitrary<Integer> years = Arbitraries.integers().between(1, 25);
        Arbitrary<DayCountType> dc = Arbitraries.of(
                DayCountType.THIRTY_360_US,
                DayCountType.THIRTY_E_360,
                DayCountType.ACT_360,
                DayCountType.ACT_365_FIXED,
                DayCountType.ACT_ACT_ISDA);
        Arbitrary<BusinessDayConventionType> bdc = Arbitraries.of(BusinessDayConventionType.values());
        Arbitrary<Integer> settleDays = Arbitraries.integers().between(0, 200);

        return Combinators.combine(faceIdx, years, dc, bdc, settleDays)
                .as((fMul, yrs, dayCount, bdcType, off) -> {
                    LocalDate issue = LocalDate.of(2025, 1, 15);
                    LocalDate maturity = issue.plusYears(yrs);
                    TermSheet ts = TermSheet.builder()
                            .instrumentId("ZERO-PROP-" + fMul)
                            .faceValue(BigDecimal.valueOf(fMul * 100L))
                            .currency("USD")
                            .couponRate(BigDecimal.ZERO)
                            .issueDate(issue)
                            .maturityDate(maturity)
                            .frequency(Frequency.ZERO)
                            .dayCount(dayCount)
                            .businessDayConvention(bdcType)
                            .calendarId("WEEKEND_ONLY")
                            .build();
                    return new BondCase(ts, issue.plusDays(off));
                });
    }

    // Invariant 1: yield(price(y)) = y
    @Property(tries = 1000)
    void invariant01_roundTripYieldOfPrice(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "-0.04", max = "0.35") BigDecimal yieldRate) {
        BigDecimal y = yieldRate.setScale(4, RoundingMode.HALF_EVEN);
        PricingResult priced = pricingService.price(bc.termSheet(), bc.settlementDate(), y);
        Yield solved = pricingService.yield(bc.termSheet(), bc.settlementDate(), priced.cleanPrice());
        assertThat(solved.rate().doubleValue()).isCloseTo(y.doubleValue(), within(1e-7));
    }

    // Invariant 2: price(yield(p)) = p
    @Property(tries = 1000)
    void invariant02_roundTripPriceOfYield(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "0.35", max = "1.45") BigDecimal priceRatio) {
        BigDecimal targetClean = bc.termSheet().faceValue()
                .multiply(priceRatio)
                .setScale(6, RoundingMode.HALF_EVEN);
        Yield solved = pricingService.yield(bc.termSheet(), bc.settlementDate(), targetClean);
        PricingResult repriced = pricingService.price(bc.termSheet(), bc.settlementDate(), solved);
        assertThat(repriced.cleanPrice().doubleValue()).isCloseTo(targetClean.doubleValue(), within(1e-6));
    }

    // Invariant 3: clean + accrued = dirty, exact BigDecimal equality at output scale
    @Property(tries = 1000)
    void invariant03_cleanPlusAccruedEqualsDirtyExactly(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "-0.03", max = "0.25") BigDecimal yieldRate,
            @ForAll @IntRange(min = 0, max = 7) int exCouponDays) {
        TermSheet orig = bc.termSheet();
        TermSheet withEx = TermSheet.builder()
                .instrumentId(orig.instrumentId())
                .faceValue(orig.faceValue())
                .currency(orig.currency())
                .couponRate(orig.couponRate())
                .issueDate(orig.issueDate())
                .maturityDate(orig.maturityDate())
                .frequency(orig.frequency())
                .dayCount(orig.dayCount())
                .businessDayConvention(orig.businessDayConvention())
                .calendarId(orig.calendarId())
                .exCouponDays(exCouponDays)
                .build();
        PricingResult res = pricingService.price(withEx, bc.settlementDate(), yieldRate);
        assertThat(res.cleanPrice().add(res.accruedInterest())).isEqualTo(res.dirtyPrice());
    }

    // Invariant 4: price strictly decreases as yield increases
    @Property(tries = 1000)
    void invariant04_priceStrictlyDecreasesAsYieldIncreases(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "-0.03", max = "0.20") BigDecimal yLow,
            @ForAll @BigRange(min = "0.0005", max = "0.10") @Scale(4) BigDecimal delta) {
        BigDecimal yHigh = yLow.add(delta);
        PricingResult pLow = pricingService.price(bc.termSheet(), bc.settlementDate(), yLow);
        PricingResult pHigh = pricingService.price(bc.termSheet(), bc.settlementDate(), yHigh);
        assertThat(pLow.dirtyPrice()).isGreaterThan(pHigh.dirtyPrice());
        assertThat(pLow.cleanPrice()).isGreaterThan(pHigh.cleanPrice());
    }

    // Invariant 5: price is convex in yield (second difference >= 0)
    @Property(tries = 1000)
    void invariant05_priceIsConvexInYield(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "0.00", max = "0.20") BigDecimal yMid) {
        BigDecimal h = new BigDecimal("0.005");
        BigDecimal pDown = pricingService.price(bc.termSheet(), bc.settlementDate(), yMid.subtract(h)).dirtyPrice();
        BigDecimal pMid = pricingService.price(bc.termSheet(), bc.settlementDate(), yMid).dirtyPrice();
        BigDecimal pUp = pricingService.price(bc.termSheet(), bc.settlementDate(), yMid.add(h)).dirtyPrice();
        BigDecimal secondDiff = pDown.subtract(pMid.multiply(BigDecimal.valueOf(2))).add(pUp);
        assertThat(secondDiff.signum()).isGreaterThanOrEqualTo(0);
    }

    // Invariant 6: par bond on coupon date with coupon == yield has clean == face
    @Property(tries = 1000)
    void invariant06_parBondOnCouponDateEqualsFace(
            @ForAll @IntRange(min = 1, max = 20) int faceHundreds,
            @ForAll @IntRange(min = 100, max = 1200) int couponBps,
            @ForAll @IntRange(min = 2, max = 15) int years,
            @ForAll Frequency freq,
            @ForAll DayCountType dayCount) {
        if (freq == Frequency.ZERO) {
            return;
        }
        // Par identity P = Face when c == y holds cleanly when each regular coupon equals Face * c / f
        if (dayCount != DayCountType.THIRTY_360_US
                && dayCount != DayCountType.THIRTY_E_360
                && dayCount != DayCountType.ACT_ACT_ICMA) {
            return;
        }
        BigDecimal face = BigDecimal.valueOf(faceHundreds * 100L);
        BigDecimal rate = BigDecimal.valueOf(couponBps, 4);
        LocalDate issue = LocalDate.of(2025, 1, 15);
        TermSheet ts = TermSheet.builder()
                .instrumentId("PAR-INV")
                .faceValue(face)
                .currency("USD")
                .couponRate(rate)
                .issueDate(issue)
                .maturityDate(issue.plusYears(years))
                .frequency(freq)
                .dayCount(dayCount)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .accrualRule(AccrualRule.UNADJUSTED)
                .build();

        List<CashFlow> schedule = scheduleService.generate(ts);
        LocalDate couponDate = schedule.get(0).paymentDate();
        if (!couponDate.isBefore(ts.maturityDate())) {
            return;
        }
        PricingResult res = pricingService.price(ts, couponDate, rate);
        assertThat(res.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(res.cleanPrice().doubleValue()).isCloseTo(face.doubleValue(), within(1e-6));
    }

    // Invariant 7: zero-coupon bond price = face * DF and Macaulay duration = time to maturity
    @Property(tries = 1000)
    void invariant07_zeroCouponMatchesFaceTimesDfAndDurationEqualsMaturity(
            @ForAll("validZeroCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "0.01", max = "0.20") BigDecimal yieldRate,
            @ForAll CompoundingType compounding) {
        TermSheet ts = bc.termSheet();
        Bond bond = Bond.of(ts);
        List<CashFlow> schedule = scheduleService.generate(bond);
        LocalDate paymentDate = schedule.get(0).paymentDate();

        double t = DayCountRegistry.get(ts.dayCount()).yearFraction(bc.settlementDate(), paymentDate);
        double df = CompoundingConvention.forType(compounding).discountFactor(yieldRate.doubleValue(), t, 1);
        double expectedPrice = ts.faceValue().doubleValue() * df;

        Yield y = new Yield(yieldRate, compounding, Frequency.ANNUAL);
        PricingResult res = pricingService.price(bond, bc.settlementDate(), y);

        assertThat(res.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(res.cleanPrice()).isEqualByComparingTo(res.dirtyPrice());
        assertThat(res.dirtyPrice().doubleValue()).isCloseTo(expectedPrice, within(1e-6));
        assertThat(res.macaulayDuration().doubleValue()).isCloseTo(t, within(1e-7));
    }

    // Invariant 8: sum of principal = face and no negative cash flows (bullet + amortizing)
    @Property(tries = 1000)
    void invariant08_sumOfPrincipalEqualsFaceAndNoNegativeCashFlows(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll boolean amortizing) {
        TermSheet ts = bc.termSheet();
        if (amortizing) {
            BigDecimal half = ts.faceValue().divide(BigDecimal.valueOf(2), 8, RoundingMode.HALF_EVEN);
            BigDecimal rem = ts.faceValue().subtract(half);
            LocalDate midDate = ts.issueDate().plusYears(1);
            if (!midDate.isBefore(ts.maturityDate())) {
                return;
            }
            ts = TermSheet.builder()
                    .instrumentId(ts.instrumentId())
                    .faceValue(ts.faceValue())
                    .currency(ts.currency())
                    .couponRate(ts.couponRate())
                    .issueDate(ts.issueDate())
                    .maturityDate(ts.maturityDate())
                    .frequency(ts.frequency())
                    .dayCount(ts.dayCount())
                    .businessDayConvention(ts.businessDayConvention())
                    .calendarId(ts.calendarId())
                    .amortizationSchedule(List.of(
                            new AmortizationStep(midDate, half),
                            new AmortizationStep(ts.maturityDate(), rem)))
                    .build();
        }
        List<CashFlow> flows = scheduleService.generate(ts);
        BigDecimal sumPrincipal = BigDecimal.ZERO;
        LocalDate prevPay = null;
        for (CashFlow cf : flows) {
            assertThat(cf.interest().signum()).isGreaterThanOrEqualTo(0);
            assertThat(cf.principal().signum()).isGreaterThanOrEqualTo(0);
            assertThat(cf.outstandingNotional().signum()).isGreaterThan(0);
            if (prevPay != null) {
                assertThat(cf.paymentDate()).isAfter(prevPay);
            }
            prevPay = cf.paymentDate();
            sumPrincipal = sumPrincipal.add(cf.principal());
        }
        assertThat(sumPrincipal).isEqualByComparingTo(ts.faceValue());
    }

    // Invariant 9: accrued is 0 on a coupon date and never exceeds the coupon amount
    @Property(tries = 1000)
    void invariant09_accruedIsZeroOnCouponDateAndNeverExceedsCoupon(
            @ForAll("validCouponBonds") BondCase bc) {
        TermSheet ts = bc.termSheet();
        Bond bond = Bond.of(ts);
        List<CashFlow> flows = scheduleService.generate(bond);

        // Between coupons
        PricingResult midRes = pricingService.price(bond, bc.settlementDate(), Yield.periodic(
                new BigDecimal("0.05"), ts.frequency()));
        CashFlow active = flows.stream()
                .filter(cf -> cf.paymentDate().isAfter(bc.settlementDate()))
                .findFirst()
                .orElseThrow();
        assertThat(midRes.accruedInterest()).isLessThanOrEqualTo(active.interest().add(new BigDecimal("1e-7")));
        assertThat(midRes.accruedInterest().signum()).isGreaterThanOrEqualTo(0);

        // Exactly on accrualStart (coupon date) when paymentDate == accrualStart
        for (int i = 0; i < flows.size() - 1; i++) {
            CashFlow curr = flows.get(i);
            CashFlow next = flows.get(i + 1);
            if (curr.paymentDate().equals(next.accrualStart()) && next.accrualStart().isBefore(ts.maturityDate())) {
                PricingResult onCpn = pricingService.price(
                        bond, next.accrualStart(), Yield.periodic(new BigDecimal("0.05"), ts.frequency()));
                assertThat(onCpn.accruedInterest()).isEqualByComparingTo(BigDecimal.ZERO);
                break;
            }
        }
    }

    // Invariant 10: analytic duration matches finite differences and DV01 consistent with duration
    @Property(tries = 1000)
    void invariant10_durationAndDv01ConsistentWithFiniteDifferences(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "0.01", max = "0.20") BigDecimal y) {
        BigDecimal h = new BigDecimal("0.0001");
        PricingResult base = pricingService.price(bc.termSheet(), bc.settlementDate(), y);
        PricingResult up = pricingService.price(bc.termSheet(), bc.settlementDate(), y.add(h));
        PricingResult down = pricingService.price(bc.termSheet(), bc.settlementDate(), y.subtract(h));

        double p0 = base.dirtyPrice().doubleValue();
        double pUp = up.dirtyPrice().doubleValue();
        double pDown = down.dirtyPrice().doubleValue();
        double fdModDur = -(pUp - pDown) / (2.0 * h.doubleValue() * p0);
        double expectedDv01 = p0 * base.modifiedDuration().doubleValue() * 1e-4;

        assertThat(base.modifiedDuration().doubleValue()).isCloseTo(fdModDur, within(1e-4));
        assertThat(base.dv01().doubleValue()).isCloseTo(expectedDv01, within(1e-6));
    }

    // Invariant 13: batch preserves order and isolates per-item errors
    @Property(tries = 1000)
    void invariant13_batchOrderPreservedAndErrorsIsolated(@ForAll List<Boolean> validFlags) {
        if (validFlags.isEmpty()) {
            return;
        }
        int size = Math.min(validFlags.size(), 15);
        ApiProperties props = new ApiProperties();
        BondPricingController controller = new BondPricingController(
                scheduleService,
                pricingService,
                curvePricingService,
                elasticityService,
                props,
                Validation.buildDefaultValidatorFactory().getValidator());

        List<PriceRequest> items = new ArrayList<>(size);
        int expectedSuccess = 0;
        for (int i = 0; i < size; i++) {
            boolean ok = validFlags.get(i);
            if (ok) {
                expectedSuccess++;
            }
            TermSheetDto dto = new TermSheetDto(
                    "B-" + i,
                    ok ? new BigDecimal("1000") : new BigDecimal("-100"),
                    "USD",
                    new BigDecimal("0.05"),
                    LocalDate.of(2025, 1, 15),
                    null,
                    LocalDate.of(2028, 1, 15),
                    null,
                    null,
                    Frequency.SEMI_ANNUAL,
                    DayCountType.ACT_365_FIXED,
                    BusinessDayConventionType.MODIFIED_FOLLOWING,
                    "WEEKEND_ONLY",
                    AccrualRule.UNADJUSTED,
                    CompoundingType.PERIODIC,
                    0,
                    0,
                    null);
            items.add(new PriceRequest(dto, LocalDate.of(2025, 4, 10), null,
                    new YieldDto(new BigDecimal("0.05"), null, null), null, false));
        }

        BatchPriceResponse response = controller.priceBatch(new BatchPriceRequest(items));
        assertThat(response.totalCount()).isEqualTo(size);
        assertThat(response.successCount()).isEqualTo(expectedSuccess);
        assertThat(response.failureCount()).isEqualTo(size - expectedSuccess);

        for (int i = 0; i < size; i++) {
            BatchPriceItemResult item = response.items().get(i);
            assertThat(item.index()).isEqualTo(i);
            assertThat(item.instrumentId()).isEqualTo("B-" + i);
            assertThat(item.success()).isEqualTo(validFlags.get(i));
            if (validFlags.get(i)) {
                assertThat(item.result()).isNotNull();
                assertThat(item.errorCode()).isNull();
            } else {
                assertThat(item.result()).isNull();
                assertThat(item.errorCode()).isNotBlank();
            }
        }
    }

    // Invariant 14: adjusting BDC never puts a payment date on a weekend or holiday
    @Property(tries = 1000)
    void invariant14_adjustedPaymentDatesNeverLandOnHolidayOrWeekend(
            @ForAll("validCouponBonds") BondCase bc) {
        TermSheet ts = bc.termSheet();
        if (ts.businessDayConvention() == BusinessDayConventionType.UNADJUSTED) {
            return;
        }
        HolidayCalendar cal = HolidayCalendarRegistry.resolve(ts.calendarId());
        List<CashFlow> flows = scheduleService.generate(ts);
        for (CashFlow cf : flows) {
            assertThat(cal.isBusinessDay(cf.paymentDate()))
                    .as("Payment date %s must be business day under %s/%s",
                            cf.paymentDate(), ts.businessDayConvention(), cal.id())
                    .isTrue();
        }
    }

    // Invariant 15: Z-spread = 0 when market price equals curve price
    @Property(tries = 1000)
    void invariant15_zSpreadIsZeroAtCurvePrice(
            @ForAll("validCouponBonds") BondCase bc,
            @ForAll @BigRange(min = "0.02", max = "0.10") BigDecimal rShort,
            @ForAll @BigRange(min = "0.02", max = "0.12") BigDecimal rLong,
            @ForAll InterpolationType interp) {
        ZeroCurve curve = ZeroCurve.fromMarketData(MarketData.builder()
                .valuationDate(bc.settlementDate())
                .dayCount(DayCountType.ACT_365_FIXED)
                .interpolation(interp)
                .extrapolation(ExtrapolationPolicy.FLAT)
                .rejectNonMonotonicDf(false)
                .pillars(List.of(
                        CurvePillar.ofTenor(0.5, rShort.doubleValue()),
                        CurvePillar.ofTenor(5.0, 0.5 * (rShort.doubleValue() + rLong.doubleValue())),
                        CurvePillar.ofTenor(20.0, rLong.doubleValue())))
                .build());

        CurvePricingResult priced = curvePricingService.price(bc.termSheet(), bc.settlementDate(), curve);
        BigDecimal z = curvePricingService.zSpread(
                bc.termSheet(), bc.settlementDate(), curve, priced.cleanPrice());
        assertThat(z.doubleValue()).isCloseTo(0.0, within(1e-9));
    }
}
