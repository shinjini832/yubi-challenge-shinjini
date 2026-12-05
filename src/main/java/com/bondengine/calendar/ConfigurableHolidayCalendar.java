package com.bondengine.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Immutable {@link HolidayCalendar} backed by an explicit set of weekend days and holiday dates.
 */
public final class ConfigurableHolidayCalendar implements HolidayCalendar {

    private final String id;
    private final Set<DayOfWeek> weekendDays;
    private final Set<LocalDate> holidays;
    private final int cachedHashCode;

    /**
     * Creates an immutable calendar instance.
     *
     * @param id          non-blank calendar identifier
     * @param weekendDays days of the week treated as weekends
     * @param holidays    holiday dates (sorted deterministically)
     */
    public ConfigurableHolidayCalendar(String id, Set<DayOfWeek> weekendDays, Set<LocalDate> holidays) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Calendar id must not be blank");
        }
        Objects.requireNonNull(weekendDays, "weekendDays must not be null");
        Objects.requireNonNull(holidays, "holidays must not be null");
        this.id = id;
        this.weekendDays = weekendDays.isEmpty()
                ? Collections.emptySet()
                : Collections.unmodifiableSet(EnumSet.copyOf(weekendDays));
        this.holidays = Collections.unmodifiableSet(new TreeSet<>(holidays));
        this.cachedHashCode = Objects.hash(this.id, this.weekendDays, this.holidays);
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public boolean isWeekend(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return weekendDays.contains(date.getDayOfWeek());
    }

    @Override
    public boolean isHoliday(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return holidays.contains(date);
    }

    @Override
    public Set<DayOfWeek> weekendDays() {
        return weekendDays;
    }

    @Override
    public Set<LocalDate> holidays() {
        return holidays;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof ConfigurableHolidayCalendar that)) {
            return false;
        }
        return id.equals(that.id)
                && weekendDays.equals(that.weekendDays)
                && holidays.equals(that.holidays);
    }

    @Override
    public int hashCode() {
        return cachedHashCode;
    }

    @Override
    public String toString() {
        return "ConfigurableHolidayCalendar[id=" + id
                + ", weekendDays=" + weekendDays
                + ", holidayCount=" + holidays.size() + "]";
    }
}
