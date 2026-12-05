package com.bondengine.convention;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 30/360 US (Bond Basis with end-of-February adjustments, matching ISDA 2006 / QuantLib US convention).
 */
public final class Thirty360UsDayCount implements DayCountConvention {

    @Override
    public DayCountType type() {
        return DayCountType.THIRTY_360_US;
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
        int d1 = start.getDayOfMonth();

        int y2 = end.getYear();
        int m2 = end.getMonthValue();
        int d2 = end.getDayOfMonth();

        boolean startLastFeb = isLastDayOfFebruary(start);
        boolean endLastFeb = isLastDayOfFebruary(end);

        if (d2 == 31 && d1 >= 30) {
            d2 = 30;
        }
        if (d1 == 31) {
            d1 = 30;
        }
        if (startLastFeb) {
            if (endLastFeb) {
                d2 = 30;
            }
            d1 = 30;
        }

        return 360L * (y2 - y1) + 30L * (m2 - m1) + (d2 - d1);
    }

    private static boolean isLastDayOfFebruary(LocalDate date) {
        return date.getMonthValue() == 2 && date.getDayOfMonth() == date.lengthOfMonth();
    }
}
