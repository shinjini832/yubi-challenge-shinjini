package com.bondengine.calendar;

import com.bondengine.common.CalendarLoadException;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Registry of built-in and classpath-bundled {@link HolidayCalendar} instances, plus runtime lookup.
 */
public final class HolidayCalendarRegistry {

    private static final Map<String, HolidayCalendar> BUILT_IN;

    static {
        Map<String, HolidayCalendar> map = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        HolidayCalendar weekendOnly = HolidayCalendarLoader.loadFromClasspath("calendars/weekend-only.json");
        HolidayCalendar indiaSample = HolidayCalendarLoader.loadFromClasspath("calendars/india-sample.json");
        map.put(weekendOnly.id(), weekendOnly);
        map.put(indiaSample.id(), indiaSample);
        BUILT_IN = Collections.unmodifiableMap(map);
    }

    private HolidayCalendarRegistry() {
    }

    /**
     * Resolves a built-in calendar by id (case-insensitive) or loads a calendar from a filesystem path
     * if {@code calendarRef} ends with {@code .json} or {@code .csv} or starts with {@code file:}.
     *
     * @param calendarRef calendar id (e.g., {@code "WEEKEND_ONLY"}, {@code "IN_SAMPLE"}) or file path
     * @return resolved {@link HolidayCalendar}
     * @throws CalendarLoadException if the reference cannot be resolved
     */
    public static HolidayCalendar resolve(String calendarRef) {
        if (calendarRef == null || calendarRef.isBlank()) {
            throw new CalendarLoadException("Calendar reference must not be blank");
        }
        String trimmed = calendarRef.trim();
        HolidayCalendar builtIn = BUILT_IN.get(trimmed);
        if (builtIn != null) {
            return builtIn;
        }
        if (trimmed.startsWith("file:")) {
            return HolidayCalendarLoader.loadFromPath(Path.of(trimmed.substring("file:".length())));
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".json") || lower.endsWith(".csv")) {
            return HolidayCalendarLoader.loadFromPath(Path.of(trimmed));
        }
        throw new CalendarLoadException("Unknown holiday calendar: " + calendarRef);
    }
}
