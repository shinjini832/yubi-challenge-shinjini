package com.bondengine.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Standard Saturday/Sunday weekend-only {@link HolidayCalendar} with no public holidays.
 */
public final class WeekendOnlyCalendar implements HolidayCalendar {

    /**
     * Singleton instance for Saturday/Sunday weekend-only calendar.
     */
    public static final WeekendOnlyCalendar INSTANCE = new WeekendOnlyCalendar();

    private static final Set<DayOfWeek> WEEKENDS =
            Collections.unmodifiableSet(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));

    private WeekendOnlyCalendar() {
    }

    @Override
    public String id() {
        return "WEEKEND_ONLY";
    }

    @Override
    public boolean isWeekend(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return WEEKENDS.contains(date.getDayOfWeek());
    }

    @Override
    public boolean isHoliday(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return false;
    }

    @Override
    public Set<DayOfWeek> weekendDays() {
        return WEEKENDS;
    }

    @Override
    public Set<LocalDate> holidays() {
        return Collections.emptySet();
    }
}
