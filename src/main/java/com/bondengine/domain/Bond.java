package com.bondengine.domain;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.calendar.HolidayCalendarRegistry;
import com.bondengine.common.ErrorCode;
import com.bondengine.common.InvalidTermSheetException;

/**
 * Immutable bond instrument pairing a validated {@link TermSheet} with its resolved {@link HolidayCalendar}.
 *
 * @param termSheet validated bond term sheet
 * @param calendar  holiday calendar used for payment date and settlement adjustments
 */
public record Bond(TermSheet termSheet, HolidayCalendar calendar) {

    /**
     * Validates non-null term sheet and calendar.
     */
    public Bond {
        if (termSheet == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "termSheet must not be null");
        }
        if (calendar == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "calendar must not be null");
        }
    }

    /**
     * Constructs a {@link Bond} resolving the calendar from {@link TermSheet#calendarId()}.
     *
     * @param termSheet validated term sheet
     * @return bond instance
     */
    public static Bond of(TermSheet termSheet) {
        if (termSheet == null) {
            throw new InvalidTermSheetException(ErrorCode.MISSING_REQUIRED_FIELD, "termSheet must not be null");
        }
        return new Bond(termSheet, HolidayCalendarRegistry.resolve(termSheet.calendarId()));
    }
}
