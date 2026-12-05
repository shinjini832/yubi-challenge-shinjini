package com.bondengine.convention;

import static org.assertj.core.api.Assertions.assertThat;

import com.bondengine.calendar.HolidayCalendar;
import com.bondengine.calendar.HolidayCalendarRegistry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class BusinessDayConventionTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void modifiedFollowingRollsBackAtMonthEnd() {
        HolidayCalendar weekendOnly = HolidayCalendarRegistry.resolve("WEEKEND_ONLY");
        BusinessDayConvention modFollowing = BusinessDayRegistry.get(BusinessDayConventionType.MODIFIED_FOLLOWING);
        BusinessDayConvention following = BusinessDayRegistry.get(BusinessDayConventionType.FOLLOWING);
        BusinessDayConvention preceding = BusinessDayRegistry.get(BusinessDayConventionType.PRECEDING);
        BusinessDayConvention unadjusted = BusinessDayRegistry.get(BusinessDayConventionType.UNADJUSTED);

        LocalDate satMonthEnd = LocalDate.of(2025, 5, 31);
        assertThat(modFollowing.adjust(satMonthEnd, weekendOnly)).isEqualTo(LocalDate.of(2025, 5, 30));
        assertThat(following.adjust(satMonthEnd, weekendOnly)).isEqualTo(LocalDate.of(2025, 6, 2));
        assertThat(preceding.adjust(satMonthEnd, weekendOnly)).isEqualTo(LocalDate.of(2025, 5, 30));
        assertThat(unadjusted.adjust(satMonthEnd, weekendOnly)).isEqualTo(satMonthEnd);
    }

    @Test
    void matchesAllQuantLibBusinessDayVectors() throws IOException {
        try (InputStream stream = getClass().getClassLoader()
                .getResourceAsStream("golden/business_day_vectors.json")) {
            assertThat(stream).isNotNull();
            JsonNode root = MAPPER.readTree(stream);
            JsonNode vectors = root.get("vectors");
            assertThat(vectors).isNotNull();
            assertThat(vectors.size()).isGreaterThan(80);

            for (JsonNode entry : vectors) {
                HolidayCalendar calendar = HolidayCalendarRegistry.resolve(entry.get("calendarId").asText());
                BusinessDayConventionType type =
                        BusinessDayConventionType.valueOf(entry.get("convention").asText());
                BusinessDayConvention bdc = BusinessDayRegistry.get(type);
                LocalDate input = LocalDate.parse(entry.get("inputDate").asText());
                LocalDate expected = LocalDate.parse(entry.get("adjustedDate").asText());

                assertThat(bdc.adjust(input, calendar))
                        .as("%s %s %s", entry.get("calendarId").asText(), type, entry.get("label").asText())
                        .isEqualTo(expected);
            }
        }
    }
}
