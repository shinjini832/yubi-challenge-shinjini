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

        long refStartEpoch = refPeriodStart.toEpochDay();
        long refEndEpoch = refPeriodEnd.toEpochDay();
        if (refEndEpoch <= refStartEpoch) {
            throw new IllegalArgumentException(
                    "Reference period end must be after start: " + refPeriodStart + " .. " + refPeriodEnd);
        }

        // Estimate reference period length in months (matches QuantLib ActualActual::ISMA_Impl)
        long refDays = refEndEpoch - refStartEpoch;
        int months = (int) Math.round(12.0 * refDays / 365.0);
        if (months == 0) {
            refPeriodStart = d1;
            refPeriodEnd = d1.plusYears(1);
            refStartEpoch = refPeriodStart.toEpochDay();
            refEndEpoch = refPeriodEnd.toEpochDay();
            months = 12;
        }
        double period = months / 12.0;

        long d1Epoch = d1.toEpochDay();
        long d2Epoch = d2.toEpochDay();

        if (d2Epoch <= refEndEpoch) {
            if (d1Epoch >= refStartEpoch) {
                if (d1Epoch == refStartEpoch && d2Epoch == refEndEpoch) {
                    return period;
                }
                return period * (d2Epoch - d1Epoch) / (double) (refEndEpoch - refStartEpoch);
            }
            // Start precedes reference period: step backward by regular month intervals
            LocalDate newRefStart = refPeriodStart;
            long newRefStartEpoch = refStartEpoch;
            long newRefEndEpoch = refEndEpoch;
            double sum = 0.0;
            long curEndEpoch = d2Epoch;
            while (d1Epoch < newRefStartEpoch) {
                double denom = newRefEndEpoch - newRefStartEpoch;
                if (curEndEpoch >= newRefStartEpoch) {
                    sum += period * (curEndEpoch - newRefStartEpoch) / denom;
                    curEndEpoch = newRefStartEpoch;
                }
                newRefEndEpoch = newRefStartEpoch;
                newRefStart = newRefStart.minusMonths(months);
                newRefStartEpoch = newRefStart.toEpochDay();
            }
            double denom = newRefEndEpoch - newRefStartEpoch;
            sum += period * (curEndEpoch - d1Epoch) / denom;
            return sum;
        }

        // Long period extending past refPeriodEnd: step forward by regular month intervals
        double sum = 0.0;
        if (d1Epoch < refStartEpoch) {
            sum += computeForward(d1, refPeriodStart, refPeriodStart.minusMonths(months), refPeriodStart);
            d1Epoch = refStartEpoch;
        }
        double firstDenom = refEndEpoch - refStartEpoch;
        sum += period * (refEndEpoch - d1Epoch) / firstDenom;

        LocalDate newRefStart = refPeriodEnd;
        long newRefStartEpoch = refEndEpoch;
        LocalDate newRefEnd = refPeriodEnd.plusMonths(months);
        long newRefEndEpoch = newRefEnd.toEpochDay();
        while (d2Epoch > newRefEndEpoch) {
            sum += period;
            newRefStart = newRefEnd;
            newRefStartEpoch = newRefEndEpoch;
            newRefEnd = newRefStart.plusMonths(months);
            newRefEndEpoch = newRefEnd.toEpochDay();
        }
        double lastDenom = newRefEndEpoch - newRefStartEpoch;
        sum += period * (d2Epoch - newRefStartEpoch) / lastDenom;
        return sum;
    }
}
