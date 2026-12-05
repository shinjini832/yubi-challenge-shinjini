package com.bondengine.convention;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 30E/360 (Eurobond Basis): days 31 are mapped to 30 for both dates independently; February is not adjusted.
 */
public final class ThirtyE360DayCount implements DayCountConvention {

    @Override
    public DayCountType type() {
        return DayCountType.THIRTY_E_360;
    }

    @Override
    public long dayCount(LocalDate start, LocalDate end) {
        Objects.requireNonNull(start, "start must not be null");
        Objects.requireNonNull(end, "end must not be null");
        if (start.equals(end)) {
            return 0L;
        }
        if (end.isBefore(start)) {
            return -computeDays(end, start);
        }
        return computeDays(start, end);
    }

    @Override
    public double yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd) {
        return dayCount(start, end) / 360.0;
    }

    private static long computeDays(LocalDate start, LocalDate end) {
        int y1 = start.getYear();
        int m1 = start.getMonthValue();
        int d1 = Math.min(start.getDayOfMonth(), 30);

        int y2 = end.getYear();
        int m2 = end.getMonthValue();
        int d2 = Math.min(end.getDayOfMonth(), 30);

        return 360L * (y2 - y1) + 30L * (m2 - m1) + (d2 - d1);
    }
}
