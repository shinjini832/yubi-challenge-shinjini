package com.bondengine.convention;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Actual/Actual ICMA (ISMA Rule 251) day-count convention using coupon reference periods.
 */
public final class ActualActualIcmaDayCount implements DayCountConvention {

    @Override
    public DayCountType type() {
        return DayCountType.ACT_ACT_ICMA;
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
            return -computeForward(end, start, refStart, refEnd);
        }
        return computeForward(start, end, refStart, refEnd);
    }

    private static double computeForward(LocalDate d1, LocalDate d2, LocalDate d3, LocalDate d4) {
        LocalDate refPeriodStart = d3 != null ? d3 : d1;
        LocalDate refPeriodEnd = d4 != null ? d4 : d2;

        if (!refPeriodEnd.isAfter(refPeriodStart)) {
            throw new IllegalArgumentException(
                    "Reference period end must be after start: " + refPeriodStart + " .. " + refPeriodEnd);
        }

        // Estimate reference period length in months (matches QuantLib ActualActual::ISMA_Impl)
        long refDays = ChronoUnit.DAYS.between(refPeriodStart, refPeriodEnd);
        int months = (int) Math.round(12.0 * refDays / 365.0);
        if (months == 0) {
            refPeriodStart = d1;
            refPeriodEnd = d1.plusYears(1);
            months = 12;
        }
        double period = months / 12.0;

        if (!d2.isAfter(refPeriodEnd)) {
            if (!d1.isBefore(refPeriodStart)) {
                double denom = ChronoUnit.DAYS.between(refPeriodStart, refPeriodEnd);
                return period * ChronoUnit.DAYS.between(d1, d2) / denom;
            }
            // Start precedes reference period: step backward by regular month intervals
            LocalDate newRefStart = refPeriodStart;
            LocalDate newRefEnd = refPeriodEnd;
            double sum = 0.0;
            LocalDate curEnd = d2;
            while (d1.isBefore(newRefStart)) {
                double denom = ChronoUnit.DAYS.between(newRefStart, newRefEnd);
                if (!curEnd.isBefore(newRefStart)) {
                    sum += period * ChronoUnit.DAYS.between(newRefStart, curEnd) / denom;
                    curEnd = newRefStart;
                }
                newRefEnd = newRefStart;
                newRefStart = newRefEnd.minusMonths(months);
            }
            double denom = ChronoUnit.DAYS.between(newRefStart, newRefEnd);
            sum += period * ChronoUnit.DAYS.between(d1, curEnd) / denom;
            return sum;
        }

        // Long period extending past refPeriodEnd: step forward by regular month intervals
        double sum = 0.0;
        if (d1.isBefore(refPeriodStart)) {
            sum += computeForward(d1, refPeriodStart, refPeriodStart.minusMonths(months), refPeriodStart);
            d1 = refPeriodStart;
        }
        double firstDenom = ChronoUnit.DAYS.between(refPeriodStart, refPeriodEnd);
        sum += period * ChronoUnit.DAYS.between(d1, refPeriodEnd) / firstDenom;

        LocalDate newRefStart = refPeriodEnd;
        LocalDate newRefEnd = refPeriodEnd.plusMonths(months);
        while (d2.isAfter(newRefEnd)) {
            sum += period;
            newRefStart = newRefEnd;
            newRefEnd = newRefStart.plusMonths(months);
        }
        double lastDenom = ChronoUnit.DAYS.between(newRefStart, newRefEnd);
        sum += period * ChronoUnit.DAYS.between(newRefStart, d2) / lastDenom;
        return sum;
    }
}
