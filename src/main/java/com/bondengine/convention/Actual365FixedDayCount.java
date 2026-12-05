package com.bondengine.convention;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Actual/365 Fixed day-count convention.
 */
public final class Actual365FixedDayCount implements DayCountConvention {

    @Override
    public DayCountType type() {
        return DayCountType.ACT_365_FIXED;
    }

    @Override
    public long dayCount(LocalDate start, LocalDate end) {
        Objects.requireNonNull(start, "start must not be null");
        Objects.requireNonNull(end, "end must not be null");
        return ChronoUnit.DAYS.between(start, end);
    }

    @Override
    public double yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd) {
        return dayCount(start, end) / 365.0;
    }
}
