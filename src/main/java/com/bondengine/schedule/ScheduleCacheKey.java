package com.bondengine.schedule;

import com.bondengine.calendar.ConfigurableHolidayCalendar;
import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.domain.Bond;
import com.bondengine.domain.TermSheet;
import java.util.Objects;

/**
 * Immutable, collision-safe cache key derived from a {@link TermSheet} and resolved {@link HolidayCalendar}.
 * Precomputes an allocation-free structural hash code while enforcing full field-level equality.
 */
final class ScheduleCacheKey {

    private final TermSheet termSheet;
    private final HolidayCalendar calendar;
    private final int hashCode;

    private ScheduleCacheKey(TermSheet termSheet, HolidayCalendar calendar, int hashCode) {
        this.termSheet = termSheet;
        this.calendar = calendar;
        this.hashCode = hashCode;
    }

    static ScheduleCacheKey of(Bond bond) {
        Objects.requireNonNull(bond, "bond must not be null");
        TermSheet ts = bond.termSheet();
        HolidayCalendar cal = bond.calendar();
        int calHash = (cal instanceof ConfigurableHolidayCalendar)
                ? cal.hashCode()
                : Objects.hash(cal.id(), cal.weekendDays(), cal.holidays());
        int hash = 31 * ts.hashCode() + calHash;
        return new ScheduleCacheKey(ts, cal, hash);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ScheduleCacheKey that)) {
            return false;
        }
        if (hashCode != that.hashCode) {
            return false;
        }
        return termSheet.equals(that.termSheet)
                && calendarEquals(calendar, that.calendar);
    }

    private static boolean calendarEquals(HolidayCalendar a, HolidayCalendar b) {
        if (a == b) {
            return true;
        }
        return a.id().equals(b.id())
                && a.weekendDays().equals(b.weekendDays())
                && a.holidays().equals(b.holidays());
    }

    @Override
    public int hashCode() {
        return hashCode;
    }
}
