package com.bondengine.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/**
 * Strategy interface for business-day and holiday determination.
 * Implementations must be immutable and thread-safe.
 */
public interface HolidayCalendar {

    /**
     * Returns the unique calendar identifier (e.g., {@code "WEEKEND_ONLY"}, {@code "IN_SAMPLE"}).
     *
     * @return calendar identifier
     */
    String id();

    /**
     * Returns true if {@code date} falls on a configured weekend day.
     *
     * @param date date to inspect
     * @return true if weekend
     */
    boolean isWeekend(LocalDate date);

    /**
     * Returns true if {@code date} is a market holiday (independent of weekends).
     *
     * @param date date to inspect
     * @return true if holiday
     */
    boolean isHoliday(LocalDate date);

    /**
     * Returns true if {@code date} is a valid business day (neither a weekend nor a holiday).
     *
     * @param date date to inspect
     * @return true if business day
     */
    default boolean isBusinessDay(LocalDate date) {
        return !isWeekend(date) && !isHoliday(date);
    }

    /**
     * Returns an unmodifiable view of configured weekend days.
     *
     * @return weekend days
     */
    Set<DayOfWeek> weekendDays();

    /**
     * Returns an unmodifiable view of configured holiday dates.
     *
     * @return holiday dates
     */
    Set<LocalDate> holidays();
}
