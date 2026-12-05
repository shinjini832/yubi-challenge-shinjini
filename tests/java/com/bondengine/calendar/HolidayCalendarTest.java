package com.bondengine.calendar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bondengine.common.CalendarLoadException;
import com.bondengine.common.ErrorCode;
import com.bondengine.convention.BusinessDayConvention;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HolidayCalendarTest {

    @Test
    void loadsBundledCalendarsFromClasspath() {
        HolidayCalendar weekendOnly = HolidayCalendarRegistry.resolve("WEEKEND_ONLY");
        assertThat(weekendOnly.isBusinessDay(LocalDate.of(2025, 1, 24))).isTrue();
        assertThat(weekendOnly.isBusinessDay(LocalDate.of(2025, 1, 25))).isFalse();
        assertThat(weekendOnly.isBusinessDay(LocalDate.of(2025, 8, 15))).isTrue();

        HolidayCalendar india = HolidayCalendarRegistry.resolve("in_sample");
        assertThat(india.id()).isEqualTo("IN_SAMPLE");
        assertThat(india.isHoliday(LocalDate.of(2025, 8, 15))).isTrue();
        assertThat(india.isBusinessDay(LocalDate.of(2025, 8, 15))).isFalse();
    }

    @Test
    void loadsCustomJsonAndCsvCalendarsFromRuntimePath(@TempDir Path tempDir) throws IOException {
        Path jsonPath = tempDir.resolve("custom-cal.json");
        Files.writeString(jsonPath, """
                {
                  "id": "CUSTOM_JSON",
                  "weekendDays": ["FRIDAY", "SATURDAY"],
                  "holidays": ["2025-12-31"]
                }
                """);

        HolidayCalendar jsonCal = HolidayCalendarRegistry.resolve(jsonPath.toString());
        assertThat(jsonCal.id()).isEqualTo("CUSTOM_JSON");
        assertThat(jsonCal.isWeekend(LocalDate.of(2025, 1, 3))).isTrue(); // Friday
        assertThat(jsonCal.isBusinessDay(LocalDate.of(2025, 1, 5))).isTrue(); // Sunday
        assertThat(jsonCal.isHoliday(LocalDate.of(2025, 12, 31))).isTrue();

        Path csvPath = tempDir.resolve("custom-cal.csv");
        Files.writeString(csvPath, """
                # id: CUSTOM_CSV
                # weekendDays: SATURDAY,SUNDAY
                date,name
                2025-05-01,May Day
                2025-12-25,Christmas
                """);

        HolidayCalendar csvCal = HolidayCalendarLoader.loadFromPath(csvPath);
        assertThat(csvCal.id()).isEqualTo("CUSTOM_CSV");
        assertThat(csvCal.isHoliday(LocalDate.of(2025, 5, 1))).isTrue();
        assertThat(csvCal.isBusinessDay(LocalDate.of(2025, 5, 2))).isTrue();
    }

    @Test
    void throwsTypedExceptionForMissingOrMalformedCalendars(@TempDir Path tempDir) throws IOException {
        assertThatThrownBy(() -> HolidayCalendarRegistry.resolve("NON_EXISTENT_CAL"))
                .isInstanceOf(CalendarLoadException.class)
                .extracting(ex -> ((CalendarLoadException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_CALENDAR);

        Path badJson = tempDir.resolve("bad.json");
        Files.writeString(badJson, "{ not valid json");
        assertThatThrownBy(() -> HolidayCalendarLoader.loadFromPath(badJson))
                .isInstanceOf(CalendarLoadException.class);
    }

    @Test
    void shiftsBusinessDaysSkippingWeekendsAndHolidays() {
        HolidayCalendar india = HolidayCalendarRegistry.resolve("IN_SAMPLE");
        // Thursday 2025-08-14 + 1 business day skips Friday 2025-08-15 (holiday) and Sat/Sun -> Monday 2025-08-18
        assertThat(BusinessDayConvention.shiftBusinessDays(LocalDate.of(2025, 8, 14), 1, india))
                .isEqualTo(LocalDate.of(2025, 8, 18));

        // Reverse shift from Monday 2025-08-18 by -1 business day -> Thursday 2025-08-14
        assertThat(BusinessDayConvention.shiftBusinessDays(LocalDate.of(2025, 8, 18), -1, india))
                .isEqualTo(LocalDate.of(2025, 8, 14));
    }
}
