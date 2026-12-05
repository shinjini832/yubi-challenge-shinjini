package com.bondengine.convention;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.common.CalendarLoadException;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Strategy interface for adjusting non-business dates according to a {@link HolidayCalendar}.
 * Implementations must be stateless and thread-safe.
 */
public interface BusinessDayConvention {

    /**
     * Maximum number of calendar days to scan before declaring a calendar degenerate.
     */
    int MAX_SEARCH_DAYS = 3660;

    /**
     * Returns the enum identifier for this convention.
     *
     * @return business-day convention type
     */
    BusinessDayConventionType type();

    /**
     * Adjusts {@code date} according to {@code calendar}.
     *
     * @param date     unadjusted date
     * @param calendar holiday calendar
     * @return adjusted date
     */
    LocalDate adjust(LocalDate date, HolidayCalendar calendar);

    /**
     * Shifts {@code date} forward (or backward if negative) by {@code businessDays} business days.
     * If {@code businessDays == 0}, returns {@code date} unchanged.
     *
     * @param date         starting date
     * @param businessDays signed number of business days to shift
     * @param calendar     holiday calendar
     * @return shifted business date
     */
    static LocalDate shiftBusinessDays(LocalDate date, int businessDays, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        if (businessDays == 0) {
            return date;
        }
        int step = businessDays > 0 ? 1 : -1;
        int remaining = Math.abs(businessDays);
        LocalDate current = date;
        int scanned = 0;
        while (remaining > 0) {
            current = current.plusDays(step);
            scanned++;
            if (scanned > MAX_SEARCH_DAYS) {
                throw new CalendarLoadException(
                        "No business days found within " + MAX_SEARCH_DAYS + " days for calendar " + calendar.id());
            }
            if (calendar.isBusinessDay(current)) {
                remaining--;
            }
        }
        return current;
    }

    /**
     * Advances forward from {@code date} until a business day is reached.
     */
    static LocalDate nextBusinessDay(LocalDate date, HolidayCalendar calendar) {
        LocalDate current = date;
        int scanned = 0;
        while (!calendar.isBusinessDay(current)) {
            current = current.plusDays(1);
            scanned++;
            if (scanned > MAX_SEARCH_DAYS) {
                throw new CalendarLoadException(
                        "No business day found within " + MAX_SEARCH_DAYS + " days for calendar " + calendar.id());
            }
        }
        return current;
    }

    /**
     * Steps backward from {@code date} until a business day is reached.
     */
    static LocalDate previousBusinessDay(LocalDate date, HolidayCalendar calendar) {
        LocalDate current = date;
        int scanned = 0;
        while (!calendar.isBusinessDay(current)) {
            current = current.minusDays(1);
            scanned++;
            if (scanned > MAX_SEARCH_DAYS) {
                throw new CalendarLoadException(
                        "No business day found within " + MAX_SEARCH_DAYS + " days for calendar " + calendar.id());
            }
        }
        return current;
    }
}
