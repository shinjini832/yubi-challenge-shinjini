package com.bondengine.invariants;

import static org.assertj.core.api.Assertions.assertThat;

import com.bondengine.api.JacksonConfig;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.bondengine.pricing.PricingResult;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ConcurrencyAndDeterminismInvariantTest {

    private static TermSheet sampleTermSheet() {
        return TermSheet.builder()
                .instrumentId("DET-CACHE-01")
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
    }

    // Invariant 11: same request 10,000 times and across 16 threads yields byte-identical JSON
    @Test
    void invariant11_byteIdenticalJsonAcross10000SequentialAnd16ThreadConcurrentRuns() throws Exception {
        ObjectMapper mapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .registerModule(new JacksonConfig().bigDecimalPlainStringModule())
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

        ScheduleService scheduleService = new ScheduleService();
        PricingService pricingService = new PricingService(scheduleService);
        TermSheet ts = sampleTermSheet();
        LocalDate settle = LocalDate.of(2025, 4, 10);
        BigDecimal y = new BigDecimal("0.0690");

        byte[] expectedBytes = mapper.writeValueAsBytes(pricingService.price(ts, settle, y));
        String expectedHash = sha256Hex(expectedBytes);

        // 10,000 sequential evaluations + JSON serialization
        for (int i = 0; i < 10_000; i++) {
            byte[] actualBytes = mapper.writeValueAsBytes(pricingService.price(ts, settle, y));
            assertThat(actualBytes).isEqualTo(expectedBytes);
            assertThat(sha256Hex(actualBytes)).isEqualTo(expectedHash);
        }

        // 16 threads executing concurrently
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<String>> tasks = new ArrayList<>(1600);
            for (int i = 0; i < 1600; i++) {
                tasks.add(() -> {
                    byte[] bytes = mapper.writeValueAsBytes(pricingService.price(ts, settle, y));
                    assertThat(bytes).isEqualTo(expectedBytes);
                    return sha256Hex(bytes);
                });
            }
            for (Future<String> future : pool.invokeAll(tasks)) {
                assertThat(future.get()).isEqualTo(expectedHash);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // Invariant 12: cache transparency across cache ON, cache OFF, and 16-thread concurrent access
    @Test
    void invariant12_cacheTransparencyOnOffAndConcurrent() throws Exception {
        TermSheet ts = sampleTermSheet();
        Bond bond = Bond.of(ts);
        LocalDate settle = LocalDate.of(2025, 4, 10);
        BigDecimal y = new BigDecimal("0.0690");

        ScheduleService cached = new ScheduleService(1000, true);
        ScheduleService uncached = new ScheduleService(0, false);

        List<CashFlow> uncachedSchedule = uncached.generate(bond);
        List<CashFlow> cachedScheduleFirst = cached.generate(bond);
        List<CashFlow> cachedScheduleHit = cached.generate(bond);

        assertThat(cachedScheduleFirst).isEqualTo(uncachedSchedule);
        assertThat(cachedScheduleHit).isEqualTo(uncachedSchedule);

        PricingResult uncachedPrice = new PricingService(uncached).price(bond.termSheet(), settle, y);
        PricingService cachedPricing = new PricingService(cached);
        PricingResult cachedPrice = cachedPricing.price(bond.termSheet(), settle, y);
        assertThat(cachedPrice).isEqualTo(uncachedPrice);

        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<PricingResult>> tasks = new ArrayList<>(500);
            for (int i = 0; i < 500; i++) {
                tasks.add(() -> cachedPricing.price(bond.termSheet(), settle, y));
            }
            for (Future<PricingResult> f : pool.invokeAll(tasks)) {
                assertThat(f.get()).isEqualTo(uncachedPrice);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        return HexFormat.of().formatHex(digest);
    }
}
