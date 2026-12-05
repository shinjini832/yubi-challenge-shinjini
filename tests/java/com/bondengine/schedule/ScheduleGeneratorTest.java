package com.bondengine.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.bondengine.calendar.ConfigurableHolidayCalendar;
import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.convention.BusinessDayConvention;
import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.BusinessDayRegistry;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.AccrualRule;
import com.bondengine.domain.AmortizationStep;
import com.bondengine.domain.Bond;
import com.bondengine.domain.CashFlow;
import com.bondengine.domain.TermSheet;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ScheduleGeneratorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static void assertScheduleInvariants(Bond bond, List<CashFlow> schedule) {
        TermSheet ts = bond.termSheet();
        BusinessDayConvention bdc = BusinessDayRegistry.get(ts.businessDayConvention());

        assertThat(schedule).isNotEmpty();
        assertThat(schedule.get(0).accrualStart()).isEqualTo(ts.datedDate());
        assertThat(schedule.get(schedule.size() - 1).paymentDate())
                .isEqualTo(bdc.adjust(ts.maturityDate(), bond.calendar()));

        BigDecimal principalSum = BigDecimal.ZERO;
        LocalDate prevPayment = null;
        for (CashFlow cf : schedule) {
            if (prevPayment != null) {
                assertThat(cf.paymentDate()).isAfter(prevPayment);
            }
            assertThat(cf.interest().signum()).isGreaterThanOrEqualTo(0);
            assertThat(cf.principal().signum()).isGreaterThanOrEqualTo(0);
            assertThat(cf.outstandingNotional().signum()).isGreaterThan(0);
            principalSum = principalSum.add(cf.principal());
            prevPayment = cf.paymentDate();
        }
        assertThat(principalSum).isEqualByComparingTo(ts.faceValue());
    }

    @Test
    void generatesZeroCouponBulletSchedule() {
        TermSheet ts = TermSheet.builder()
                .instrumentId("ZERO-1")
                .faceValue(new BigDecimal("1000.00"))
                .currency("USD")
                .couponRate(BigDecimal.ZERO)
                .issueDate(LocalDate.of(2025, 1, 15))
                .maturityDate(LocalDate.of(2030, 1, 15))
                .frequency(Frequency.ZERO)
                .dayCount(DayCountType.ACT_ACT_ISDA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("WEEKEND_ONLY")
                .build();

        Bond bond = Bond.of(ts);
        List<CashFlow> schedule = ScheduleGenerator.generate(bond);
        assertScheduleInvariants(bond, schedule);
        assertThat(schedule).hasSize(1);
        assertThat(schedule.get(0).interest()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(schedule.get(0).principal()).isEqualByComparingTo("1000.00");
    }

    @Test
    void generatesShortAndLongStubsAndAdjustedAccruals() {
        TermSheet longFirstShortLast = TermSheet.builder()
                .instrumentId("STUBS-1")
                .faceValue(new BigDecimal("1000.00"))
                .currency("INR")
                .couponRate(new BigDecimal("0.08"))
                .issueDate(LocalDate.of(2024, 11, 1))
                .maturityDate(LocalDate.of(2026, 9, 1))
                .firstCouponDate(LocalDate.of(2025, 7, 15))
                .penultimateCouponDate(LocalDate.of(2026, 7, 15))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.ACT_ACT_ICMA)
                .businessDayConvention(BusinessDayConventionType.MODIFIED_FOLLOWING)
                .calendarId("IN_SAMPLE")
                .accrualRule(AccrualRule.ADJUSTED)
                .build();

        Bond bond = Bond.of(longFirstShortLast);
        List<CashFlow> schedule = ScheduleGenerator.generate(bond);
        assertScheduleInvariants(bond, schedule);
        assertThat(schedule).hasSize(4);
        // 2024-11-01 -> 2025-07-15 -> 2026-01-15 -> 2026-07-15 -> 2026-09-01
        assertThat(schedule.get(0).accrualStart()).isEqualTo(LocalDate.of(2024, 11, 1));
        assertThat(schedule.get(0).paymentDate()).isEqualTo(LocalDate.of(2025, 7, 15));
        assertThat(schedule.get(1).accrualStart()).isEqualTo(schedule.get(0).paymentDate());
        assertThat(schedule.get(3).paymentDate()).isEqualTo(LocalDate.of(2026, 9, 1));
    }

    @Test
    void preservesMonthEndOnLeapAndShortFebruaryRolls() {
        TermSheet eomBond = TermSheet.builder()
                .instrumentId("EOM-FEB29")
                .faceValue(new BigDecimal("100.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.06"))
                .issueDate(LocalDate.of(2024, 2, 29))
                .maturityDate(LocalDate.of(2026, 2, 28))
                .frequency(Frequency.SEMI_ANNUAL)
                .dayCount(DayCountType.THIRTY_360_US)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .build();

        Bond bond = Bond.of(eomBond);
        List<CashFlow> schedule = ScheduleGenerator.generate(bond);
        assertScheduleInvariants(bond, schedule);
        assertThat(schedule).extracting(CashFlow::accrualEnd)
                .containsExactly(
                        LocalDate.of(2024, 8, 31),
                        LocalDate.of(2025, 2, 28),
                        LocalDate.of(2025, 8, 31),
                        LocalDate.of(2026, 2, 28));
        // Under 30/360 US (matching QuantLib USA), Feb end -> Aug 31 is 181 days and Aug 31 -> Feb 28 is 178 days
        assertThat(schedule).extracting(CashFlow::interest)
                .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
                .containsExactly(
                        new BigDecimal("3.0166666667"),
                        new BigDecimal("2.9666666667"),
                        new BigDecimal("3.0166666667"),
                        new BigDecimal("2.9666666667"));
    }

    @Test
    void supportsAlignedAndMidPeriodAmortizationSchedules() {
        TermSheet amortizing = TermSheet.builder()
                .instrumentId("AMORT-1")
                .faceValue(new BigDecimal("1000.00"))
                .currency("USD")
                .couponRate(new BigDecimal("0.10"))
                .issueDate(LocalDate.of(2025, 1, 1))
                .maturityDate(LocalDate.of(2027, 1, 1))
                .frequency(Frequency.ANNUAL)
                .dayCount(DayCountType.THIRTY_360_US)
                .businessDayConvention(BusinessDayConventionType.UNADJUSTED)
                .calendarId("WEEKEND_ONLY")
                .amortizationSchedule(List.of(
                        new AmortizationStep(LocalDate.of(2025, 7, 1), new BigDecimal("250.00")),
                        new AmortizationStep(LocalDate.of(2026, 1, 1), new BigDecimal("250.00")),
                        new AmortizationStep(LocalDate.of(2027, 1, 1), new BigDecimal("500.00"))))
                .build();

        Bond bond = Bond.of(amortizing);
        List<CashFlow> schedule = ScheduleGenerator.generate(bond);
        assertScheduleInvariants(bond, schedule);
        assertThat(schedule).hasSize(3);

        // Period 1a: 2025-01-01 to 2025-07-01 on 1000 -> 1000 * 10% * 0.5 = 50
        assertThat(schedule.get(0).outstandingNotional()).isEqualByComparingTo("1000.00");
        assertThat(schedule.get(0).interest()).isEqualByComparingTo("50.00");
        assertThat(schedule.get(0).principal()).isEqualByComparingTo("250.00");

        // Period 1b: 2025-07-01 to 2026-01-01 on 750 -> 750 * 10% * 0.5 = 37.50
        assertThat(schedule.get(1).outstandingNotional()).isEqualByComparingTo("750.00");
        assertThat(schedule.get(1).interest()).isEqualByComparingTo("37.50");
        assertThat(schedule.get(1).principal()).isEqualByComparingTo("250.00");

        // Period 2: 2026-01-01 to 2027-01-01 on 500 -> 500 * 10% * 1.0 = 50.00
        assertThat(schedule.get(2).outstandingNotional()).isEqualByComparingTo("500.00");
        assertThat(schedule.get(2).interest()).isEqualByComparingTo("50.00");
        assertThat(schedule.get(2).principal()).isEqualByComparingTo("500.00");
    }

    @Test
    void matchesAllQuantLibScheduleGoldenVectors() throws IOException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/schedule_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors).isNotNull();
            assertThat(vectors.size()).isEqualTo(12);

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
                        .penultimateCouponDate(entry.get("penultimateCouponDate").isNull()
                                ? null : LocalDate.parse(entry.get("penultimateCouponDate").asText()))
                        .frequency(Frequency.valueOf(entry.get("frequency").asText()))
                        .dayCount(DayCountType.valueOf(entry.get("dayCount").asText()))
                        .businessDayConvention(BusinessDayConventionType.valueOf(entry.get("bdc").asText()))
                        .calendarId(entry.get("calendarId").asText())
                        .accrualRule(AccrualRule.UNADJUSTED)
                        .build();

                Bond bond = Bond.of(ts);
                List<CashFlow> actual = ScheduleGenerator.generate(bond);
                assertScheduleInvariants(bond, actual);

                JsonNode qlFlows = entry.get("cashFlows");
                List<JsonNode> qlCoupons = new ArrayList<>();
                JsonNode qlRedemption = null;
                for (JsonNode flow : qlFlows) {
                    if ("COUPON".equals(flow.get("type").asText())) {
                        qlCoupons.add(flow);
                    } else {
                        qlRedemption = flow;
                    }
                }

                String label = entry.get("calendarId").asText() + "/" + entry.get("label").asText();
                assertThat(actual).as("coupon count for %s", label).hasSameSizeAs(qlCoupons);
                assertThat(qlRedemption).isNotNull();

                for (int i = 0; i < actual.size(); i++) {
                    CashFlow cf = actual.get(i);
                    JsonNode expectedCoupon = qlCoupons.get(i);
                    assertThat(cf.accrualStart().toString())
                            .as("%s[%d] accrualStart", label, i)
                            .isEqualTo(expectedCoupon.get("accrualStart").asText());
                    assertThat(cf.accrualEnd().toString())
                            .as("%s[%d] accrualEnd", label, i)
                            .isEqualTo(expectedCoupon.get("accrualEnd").asText());
                    assertThat(cf.paymentDate().toString())
                            .as("%s[%d] paymentDate", label, i)
                            .isEqualTo(expectedCoupon.get("paymentDate").asText());
                    assertThat(cf.interest().doubleValue())
                            .as("%s[%d] interest", label, i)
                            .isCloseTo(expectedCoupon.get("amount").asDouble(), within(1e-6));
                }

                CashFlow last = actual.get(actual.size() - 1);
                assertThat(last.paymentDate().toString()).isEqualTo(qlRedemption.get("paymentDate").asText());
                assertThat(last.principal().doubleValue()).isCloseTo(qlRedemption.get("amount").asDouble(), within(1e-8));
            }
        }
    }

    @Test
    void scheduleIsIdenticalAcross1000RepeatedAndConcurrentGenerationsWithCache() throws Exception {
        TermSheet ts = TermSheet.builder()
                .instrumentId("CONCURRENT-1")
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
        Bond bond = Bond.of(ts);

        ScheduleService service = new ScheduleService(100, true);
        List<CashFlow> baseline = service.generateUncached(bond);

        // 1000 sequential calls
        for (int i = 0; i < 1000; i++) {
            assertThat(service.generate(bond)).isEqualTo(baseline);
        }

        // 1000 concurrent calls across 16 threads
        ExecutorService pool = Executors.newFixedThreadPool(16);
        try {
            List<Callable<List<CashFlow>>> tasks = new ArrayList<>(1000);
            for (int i = 0; i < 1000; i++) {
                tasks.add(() -> service.generate(bond));
            }
            List<Future<List<CashFlow>>> results = pool.invokeAll(tasks);
            for (Future<List<CashFlow>> f : results) {
                assertThat(f.get()).isEqualTo(baseline);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(service.estimatedCacheSize()).isEqualTo(1L);
        assertThat(service.cacheStats().hitCount()).isGreaterThanOrEqualTo(1999L);

        // Changing calendar holidays must not collide in the cache even with the same calendarId
        HolidayCalendar altCal = new ConfigurableHolidayCalendar(
                "IN_SAMPLE",
                EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY),
                Set.of(LocalDate.of(2025, 7, 15)));
        Bond altBond = new Bond(ts, altCal);
        List<CashFlow> altSchedule = service.generate(altBond);
        assertThat(altSchedule.get(0).paymentDate()).isEqualTo(LocalDate.of(2025, 7, 16));
        assertThat(altSchedule).isNotEqualTo(baseline);
    }
}
