package com.bondengine.convention;

import com.bondengine.calendar.HolidayCalendar;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Unadjusted convention: returns the input date verbatim regardless of weekends or holidays.
 */
public final class UnadjustedBusinessDayConvention implements BusinessDayConvention {

    @Override
    public BusinessDayConventionType type() {
        return BusinessDayConventionType.UNADJUSTED;
    }

    @Override
    public LocalDate adjust(LocalDate date, HolidayCalendar calendar) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(calendar, "calendar must not be null");
        return date;
    }
}
