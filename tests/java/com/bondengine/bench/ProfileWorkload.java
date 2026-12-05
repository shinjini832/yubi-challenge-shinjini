package com.bondengine.bench;

import com.bondengine.convention.BusinessDayConventionType;
import com.bondengine.convention.DayCountType;
import com.bondengine.convention.Frequency;
import com.bondengine.domain.TermSheet;
import com.bondengine.domain.Yield;
import com.bondengine.pricing.PricingService;
import com.bondengine.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Repeatable CPU-bound workload used for JDK Flight Recorder (JFR) hot-spot profiling.
 */
public final class ProfileWorkload {

    private ProfileWorkload() {
    }

    public static void main(String[] args) {
        ScheduleService scheduleService = new ScheduleService(10_000L, true);
        PricingService pricingService = new PricingService(scheduleService);
        LocalDate settle = LocalDate.of(2025, 4, 10);
        Yield y = Yield.periodic(new BigDecimal("0.0690"), Frequency.SEMI_ANNUAL);

        TermSheet[] pool = new TermSheet[64];
        for (int i = 0; i < pool.length; i++) {
            pool[i] = TermSheet.builder()
                    .instrumentId("PROF-" + i)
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
        }

        long sink = 0;
        for (int iter = 0; iter < 500_000; iter++) {
            sink += pricingService.price(pool[iter & 63], settle, y).cleanPrice().scale();
        }
        System.out.println("Profile workload completed, sink=" + sink);
    }
}
