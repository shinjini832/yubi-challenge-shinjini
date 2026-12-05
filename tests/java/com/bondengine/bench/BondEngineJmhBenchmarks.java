package com.bondengine.bench;

import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.CompoundingType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleGenerator;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * JMH micro- and batch-benchmarks for schedule generation, flat-yield pricing,
 * yield solving, naive BigDecimal baseline, and 10k/100k batches.
 */
@State(Scope.Benchmark)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(1)
public class BondEngineJmhBenchmarks {

    private ScheduleService cachedScheduleService;
    private ScheduleService uncachedScheduleService;
    private PricingService cachedPricingService;
    private TermSheet standardTermSheet;
    private Bond standardBond;
    private LocalDate settlementDate;
    private Yield standardYield;
    private BigDecimal standardCleanPrice;
    private TermSheet[] batch10kSheets;
    private TermSheet[] batch100kSheets;

    @Setup(Level.Trial)
    public void setUp() {
        cachedScheduleService = new ScheduleService(10_000L, true);
        uncachedScheduleService = new ScheduleService(0L, false);
        cachedPricingService = new PricingService(cachedScheduleService);

        standardTermSheet = TermSheet.builder()
                .instrumentId("BENCH-10Y-SEMI")
                .faceValue(new BigDecimal("1000.00"))
                .currency("INR")
                .couponRate(new BigDecimal("0.0725"))
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2035, 1, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("IN_SAMPLE")
                .build();
        standardBond = Bond.of(standardTermSheet);
        settlementDate = LocalDate.of(2025, 4, 10);
        standardYield = Yield.periodic(new BigDecimal("0.0690"), Frequency.SEMI_ANNUAL);

        // Warm schedule cache once for cached-path benchmarks
        PricingResult initial = cachedPricingService.price(standardBond, settlementDate, standardYield);
        standardCleanPrice = initial.cleanPrice();

        batch10kSheets = buildDistinctSheets(10_000, cachedPricingService, settlementDate, standardYield);
        batch100kSheets = buildDistinctSheets(100_000, cachedPricingService, settlementDate, standardYield);
    }

    private static TermSheet[] buildDistinctSheets(
            int count, PricingService service, LocalDate settle, Yield y) {
        // Cycle over 64 distinct bonds so cache stays realistic and warm
        int distinct = 64;
        TermSheet[] pool = new TermSheet[distinct];
        for (int i = 0; i < distinct; i++) {
            pool[i] = TermSheet.builder()
                    .instrumentId("B-" + i)
                    .faceValue(new BigDecimal("1000.00"))
                    .currency("INR")
                    .couponRate(BigDecimal.valueOf(500L + i * 5L, 4))
                    .issueDate(LocalDate.of(2025, 1, 15))
                    .maturityDate(LocalDate.of(2028 + (i % 10), 1, 15))
                    .frequency(Frequency.SEMI_ANNUAL)
                    .dayCount(DayCountType.ACT_ACT_ICMA)
                    .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                    .calendarId("IN_SAMPLE")
                    .build();
            service.price(pool[i], settle, y);
        }
        TermSheet[] result = new TermSheet[count];
        for (int i = 0; i < count; i++) {
            result[i] = pool[i % distinct];
        }
        return result;
    }

    @Benchmark
    public PricingResult priceSingleCached() {
        return cachedPricingService.price(standardBond, settlementDate, standardYield);
    }

    @Benchmark
    public PricingResult priceSingleViaTermSheetCached() {
        return cachedPricingService.price(standardTermSheet, settlementDate, standardYield);
    }

    @Benchmark
    public Yield yieldSolveCached() {
        return cachedPricingService.yield(
                standardBond,
                settlementDate,
                standardCleanPrice,
                CompoundingType.PERIODIC,
                Frequency.SEMI_ANNUAL);
    }

    @Benchmark
    public List<CashFlow> scheduleCold() {
        return ScheduleGenerator.generate(standardBond);
    }

    @Benchmark
    public List<CashFlow> scheduleCached() {
        return cachedScheduleService.generate(standardBond);
    }

    @Benchmark
    public BigDecimal[] naiveBigDecimalPriceSingle() {
        return NaiveBigDecimalPricer.price(
                standardTermSheet, settlementDate, standardYield, cachedScheduleService);
    }

    @Benchmark
    public void batch10k(Blackhole bh) {
        for (TermSheet ts : batch10kSheets) {
            bh.consume(cachedPricingService.price(ts, settlementDate, standardYield));
        }
    }

    @Benchmark
    public void batch100k(Blackhole bh) {
        for (TermSheet ts : batch100kSheets) {
            bh.consume(cachedPricingService.price(ts, settlementDate, standardYield));
        }
    }
}
