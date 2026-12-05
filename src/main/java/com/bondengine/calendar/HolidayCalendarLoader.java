package com.bondengine.calendar;

import com.bondengine.common.CalendarLoadException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Loads {@link HolidayCalendar} definitions from JSON or CSV files on disk or on the classpath.
 */
public final class HolidayCalendarLoader {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Set<DayOfWeek> DEFAULT_WEEKENDS =
            EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);

    private HolidayCalendarLoader() {
    }

    /**
     * Loads a holiday calendar from an external filesystem path.
     * Supports {@code .json} and {@code .csv} formats.
     *
     * @param path path to the calendar file
     * @return loaded immutable {@link HolidayCalendar}
     * @throws CalendarLoadException if the file is missing, unreadable, or malformed
     */
    public static HolidayCalendar loadFromPath(Path path) {
        Objects.requireNonNull(path, "path must not be null");
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            throw new CalendarLoadException("Calendar file not found: " + path);
        }
        String fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
        try (InputStream stream = Files.newInputStream(path)) {
            if (fileName.endsWith(".json")) {
                return parseJson(stream, path.toString());
            }
            if (fileName.endsWith(".csv")) {
                String fallbackId = stripExtension(path.getFileName().toString());
                return parseCsv(stream, fallbackId, path.toString());
            }
            throw new CalendarLoadException("Unsupported calendar file format (expected .json or .csv): " + path);
        } catch (CalendarLoadException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new CalendarLoadException("Failed to read calendar file: " + path, ex);
        }
    }

    /**
     * Loads a bundled holiday calendar from the classpath.
     *
     * @param resourcePath classpath location (e.g., {@code "calendars/india-sample.json"})
     * @return loaded immutable {@link HolidayCalendar}
     * @throws CalendarLoadException if the resource is missing or malformed
     */
    public static HolidayCalendar loadFromClasspath(String resourcePath) {
        if (resourcePath == null || resourcePath.isBlank()) {
            throw new CalendarLoadException("Classpath calendar resource path must not be blank");
        }
        String normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        if (cl == null) {
            cl = HolidayCalendarLoader.class.getClassLoader();
        }
        try (InputStream stream = cl.getResourceAsStream(normalized)) {
            if (stream == null) {
                throw new CalendarLoadException("Calendar classpath resource not found: " + normalized);
            }
            String lower = normalized.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".json")) {
                return parseJson(stream, normalized);
            }
            if (lower.endsWith(".csv")) {
                int slash = normalized.lastIndexOf('/');
                String fileName = slash >= 0 ? normalized.substring(slash + 1) : normalized;
                return parseCsv(stream, stripExtension(fileName), normalized);
            }
            throw new CalendarLoadException("Unsupported calendar resource format: " + normalized);
        } catch (CalendarLoadException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new CalendarLoadException("Failed to read calendar classpath resource: " + normalized, ex);
        }
    }

    private static HolidayCalendar parseJson(InputStream stream, String sourceLabel) {
        try {
            CalendarJsonDto dto = OBJECT_MAPPER.readValue(stream, CalendarJsonDto.class);
            if (dto == null || dto.id == null || dto.id.isBlank()) {
                throw new CalendarLoadException("Calendar JSON missing required 'id' field in " + sourceLabel);
            }
            Set<DayOfWeek> weekends = EnumSet.noneOf(DayOfWeek.class);
            if (dto.weekendDays == null) {
                weekends.addAll(DEFAULT_WEEKENDS);
            } else {
                for (String day : dto.weekendDays) {
                    weekends.add(parseDayOfWeek(day, sourceLabel));
                }
            }
            Set<LocalDate> holidays = new TreeSet<>();
            if (dto.holidays != null) {
                for (String rawDate : dto.holidays) {
                    holidays.add(parseDate(rawDate, sourceLabel));
                }
            }
            return new ConfigurableHolidayCalendar(dto.id.trim(), weekends, holidays);
        } catch (CalendarLoadException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new CalendarLoadException("Malformed calendar JSON in " + sourceLabel, ex);
        }
    }

    private static HolidayCalendar parseCsv(InputStream stream, String fallbackId, String sourceLabel)
            throws IOException {
        String id = fallbackId;
        Set<DayOfWeek> weekends = EnumSet.copyOf(DEFAULT_WEEKENDS);
        Set<LocalDate> holidays = new TreeSet<>();

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            boolean firstNonComment = true;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                if (trimmed.startsWith("#")) {
                    String meta = trimmed.substring(1).trim();
                    if (meta.toLowerCase(Locale.ROOT).startsWith("id:")) {
                        String candidate = meta.substring(3).trim();
                        if (!candidate.isEmpty()) {
                            id = candidate;
                        }
                    } else if (meta.toLowerCase(Locale.ROOT).startsWith("weekenddays:")) {
                        String rawDays = meta.substring("weekenddays:".length()).trim();
                        weekends = EnumSet.noneOf(DayOfWeek.class);
                        if (!rawDays.isEmpty()) {
                            for (String token : rawDays.split(",")) {
                                weekends.add(parseDayOfWeek(token, sourceLabel));
                            }
                        }
                    }
                    continue;
                }
                String[] parts = trimmed.split(",", -1);
                String firstCol = parts[0].trim();
                if (firstNonComment && firstCol.equalsIgnoreCase("date")) {
                    firstNonComment = false;
                    continue;
                }
                firstNonComment = false;
                holidays.add(parseDate(firstCol, sourceLabel));
            }
        }
        return new ConfigurableHolidayCalendar(id, weekends, holidays);
    }

    private static DayOfWeek parseDayOfWeek(String raw, String sourceLabel) {
        if (raw == null || raw.isBlank()) {
            throw new CalendarLoadException("Blank day-of-week value in " + sourceLabel);
        }
        try {
            return DayOfWeek.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new CalendarLoadException("Invalid day-of-week '" + raw + "' in " + sourceLabel, ex);
        }
    }

    private static LocalDate parseDate(String raw, String sourceLabel) {
        if (raw == null || raw.isBlank()) {
            throw new CalendarLoadException("Blank holiday date in " + sourceLabel);
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new CalendarLoadException("Invalid ISO-8601 date '" + raw + "' in " + sourceLabel, ex);
        }
    }

    private static String stripExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        return dot > 0 ? filename.substring(0, dot) : filename;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static final class CalendarJsonDto {
        public String id;
        public List<String> weekendDays;
        public List<String> holidays;
    }
}
