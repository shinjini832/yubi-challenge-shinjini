package com.bondengine.convention;

import java.time.LocalDate;
import java.time.Year;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Actual/Actual ISDA day-count convention, splitting intervals across leap and non-leap calendar years.
 */
public final class ActualActualIsdaDayCount implements DayCountConvention {

    @Override
    public DayCountType type() {
        return DayCountType.ACT_ACT_ISDA;
    }

    @Override
    public long dayCount(LocalDate start, LocalDate end) {
        Objects.requireNonNull(start, "start must not be null");
        Objects.requireNonNull(end, "end must not be null");
        return ChronoUnit.DAYS.between(start, end);
    }

    @Override
    public double yearFraction(LocalDate start, LocalDate end, LocalDate refStart, LocalDate refEnd) {
        Objects.requireNonNull(start, "start must not be null");
        Objects.requireNonNull(end, "end must not be null");
        if (start.equals(end)) {
            return 0.0;
        }
        if (end.isBefore(start)) {
            return -computeForward(end, start);
        }
        return computeForward(start, end);
    }

    private static double computeForward(LocalDate start, LocalDate end) {
        int y1 = start.getYear();
        int y2 = end.getYear();

        if (y1 == y2) {
            return ChronoUnit.DAYS.between(start, end) / yearBasis(y1);
        }

        double dib1 = yearBasis(y1);
        double dib2 = yearBasis(y2);
        long daysInFirstYear = ChronoUnit.DAYS.between(start, LocalDate.of(y1 + 1, 1, 1));
        long daysInLastYear = ChronoUnit.DAYS.between(LocalDate.of(y2, 1, 1), end);

        return (daysInFirstYear / dib1) + (y2 - y1 - 1) + (daysInLastYear / dib2);
    }

    private static double yearBasis(int year) {
        return Year.isLeap(year) ? 366.0 : 365.0;
    }
}
