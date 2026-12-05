package com.bondengine.schedule;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.domain.AmortizationStep;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable, collision-safe cache key derived from a {@link TermSheet} and resolved {@link HolidayCalendar}.
 * Uses a deterministic SHA-256 hash of all canonical fields for fast hashing and full value equality.
 */
final class ScheduleCacheKey {

    private final TermSheet termSheet;
    private final HolidayCalendar calendar;
    private final byte[] sha256;
    private final int hashCode;

    private ScheduleCacheKey(TermSheet termSheet, HolidayCalendar calendar, byte[] sha256) {
        this.termSheet = termSheet;
        this.calendar = calendar;
        this.sha256 = sha256;
        this.hashCode = Arrays.hashCode(sha256);
    }

    static ScheduleCacheKey of(Bond bond) {
        Objects.requireNonNull(bond, "bond must not be null");
        TermSheet ts = bond.termSheet();
        HolidayCalendar cal = bond.calendar();
        byte[] digest = computeDigest(ts, cal);
        return new ScheduleCacheKey(ts, cal, digest);
    }

    private static byte[] computeDigest(TermSheet ts, HolidayCalendar cal) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            update(md, ts.instrumentId());
            update(md, ts.faceValue().toPlainString());
            update(md, ts.currency());
            update(md, ts.couponRate().toPlainString());
            update(md, ts.issueDate().toString());
            update(md, ts.datedDate().toString());
            update(md, ts.maturityDate().toString());
            update(md, ts.firstCouponDate() == null ? "null" : ts.firstCouponDate().toString());
            update(md, ts.penultimateCouponDate() == null ? "null" : ts.penultimateCouponDate().toString());
            update(md, ts.frequency().name());
            update(md, ts.dayCount().name());
            update(md, ts.businessDayConvention().name());
            update(md, ts.calendarId());
            update(md, ts.accrualRule().name());
            update(md, ts.yieldCompounding().name());
            update(md, Integer.toString(ts.settlementLagDays()));
            update(md, Integer.toString(ts.exCouponDays()));
            for (AmortizationStep step : ts.amortizationSchedule()) {
                update(md, step.paymentDate().toString());
                update(md, step.principalAmount().toPlainString());
            }
            update(md, cal.id());
            for (DayOfWeek dow : cal.weekendDays().stream().sorted().toList()) {
                update(md, dow.name());
            }
            for (LocalDate holiday : cal.holidays().stream().sorted().toList()) {
                update(md, holiday.toString());
            }
            return md.digest();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static void update(MessageDigest md, String value) {
        md.update(value.getBytes(StandardCharsets.UTF_8));
        md.update((byte) '|');
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ScheduleCacheKey that)) {
            return false;
        }
        return Arrays.equals(sha256, that.sha256)
                && termSheet.equals(that.termSheet)
                && calendar.id().equals(that.calendar.id())
                && calendar.weekendDays().equals(that.calendar.weekendDays())
                && calendar.holidays().equals(that.calendar.holidays());
    }

    @Override
    public int hashCode() {
        return hashCode;
    }
}
