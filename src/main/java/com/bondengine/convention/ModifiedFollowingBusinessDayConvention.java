package com.bondengine.convention;

import com.bondengine.calendar.HolidayCalendar;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Modified Following convention: move forward unless doing so crosses into the next calendar month,
 * in which case move backward to the preceding business day.
 */
public final class ModifiedFollowingBusinessDayConvention implements BusinessDayConvention {

    @Override
    public BusinessDayConventionType type() {
        return BusinessDayConventionType.MODIFIED_FOLLOWING;
    }

    @Override
    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        LocalDate forward = BusinessDayConvention.nextBusinessDay(date, calendar);
        if (forward.getMonthValue() != date.getMonthValue() || forward.getYear() != date.getYear()) {
            return BusinessDayConvention.previousBusinessDay(date, calendar);
        }
        return forward;
    }
}
