package com.bondengine.convention;

import com.bondengine.calendar.HolidayCalendar;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Preceding convention: move non-business dates backward to the previous business day.
 */
public final class PrecedingBusinessDayConvention implements BusinessDayConvention {

    @Override
    public BusinessDayConventionType type() {
        return BusinessDayConventionType.PRECEDING;
    }

    @Override
    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        return BusinessDayConvention.previousBusinessDay(date, calendar);
    }
}
