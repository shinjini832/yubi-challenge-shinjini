package com.bondengine.convention;

import com.bondengine.calendar.HolidayCalendar;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Following convention: move non-business dates forward to the next business day.
 */
public final class FollowingBusinessDayConvention implements BusinessDayConvention {

    @Override
    public BusinessDayConventionType type() {
        return BusinessDayConventionType.FOLLOWING;
    }

    @Override
    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        return BusinessDayConvention.nextBusinessDay(date, calendar);
    }
}
