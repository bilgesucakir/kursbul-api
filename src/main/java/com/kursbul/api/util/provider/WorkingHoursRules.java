package com.kursbul.api.util.provider;

import com.kursbul.api.dto.provider.WorkingHoursRequest;
import com.kursbul.api.dto.provider.WorkingHoursResponse;
import com.kursbul.api.entity.provider.ProviderWorkingDayEntity;
import com.kursbul.api.exception.ApiException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Pure rules for the structured working hours of a provider (doc 15): validation of the request and the response shape. */
public final class WorkingHoursRules {

    private static final Pattern HH_MM = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("HH:mm");

    private WorkingHoursRules() {
    }

    /** One validated day. {@code dayOfWeek} is 1 = Monday ... 7 = Sunday. */
    public record Row(short dayOfWeek, boolean open, LocalTime opensAt, LocalTime closesAt) {
    }

    /** The validated hours: exactly 7 rows, Monday to Sunday. */
    public record Valid(List<Row> rows, boolean publicHolidaysClosed) {
    }

    /**
     * Checks the request; null (no hours) gives null. Every failure is 400 {@code WORKING_HOURS_INVALID} with a fixed message that
     * names the field path (never a sent value).
     */
    public static Valid validate(WorkingHoursRequest req) {
        if (req == null) {
            return null;
        }
        if (req.days() == null || req.days().size() != 7) {
            throw invalid("workingHours.days must hold exactly 7 days, one for each day of the week.");
        }
        if (req.publicHolidaysClosed() == null) {
            throw invalid("workingHours.publicHolidaysClosed is required (true or false).");
        }
        Map<DayOfWeek, Row> byDay = new EnumMap<>(DayOfWeek.class);
        for (int i = 0; i < 7; i++) {
            WorkingHoursRequest.Day d = req.days().get(i);
            String path = "workingHours.days[" + i + "]";
            if (d == null || d.day() == null) {
                throw invalid(path + ".day is required.");
            }
            if (d.open() == null) {
                throw invalid(path + ".open is required (true or false).");
            }
            Row row;
            if (d.open()) {
                if (d.opensAt() == null || d.closesAt() == null) {
                    throw invalid(path + ": an open day needs opensAt and closesAt.");
                }
                LocalTime opens = time(d.opensAt(), path + ".opensAt");
                LocalTime closes = time(d.closesAt(), path + ".closesAt");
                if (!closes.isAfter(opens)) {
                    throw invalid(path + ".closesAt must be later than opensAt.");
                }
                row = new Row((short) d.day().getValue(), true, opens, closes);
            } else {
                if (d.opensAt() != null || d.closesAt() != null) {
                    throw invalid(path + ": a closed day takes no opensAt or closesAt.");
                }
                row = new Row((short) d.day().getValue(), false, null, null);
            }
            if (byDay.put(d.day(), row) != null) {
                throw invalid("workingHours.days: each day of the week must appear exactly once.");
            }
        }
        List<Row> rows = new ArrayList<>(7);
        for (DayOfWeek day : DayOfWeek.values()) { // Monday to Sunday
            rows.add(byDay.get(day));
        }
        return new Valid(List.copyOf(rows), req.publicHolidaysClosed());
    }

    /** The response for stored rows; null when the provider has no hours (no rows). */
    public static WorkingHoursResponse toResponse(Boolean publicHolidaysClosed, List<ProviderWorkingDayEntity> rows) {
        if (rows.isEmpty()) {
            return null;
        }
        List<WorkingHoursResponse.Day> days = rows.stream()
                .sorted((a, b) -> Short.compare(a.getId().getDayOfWeek(), b.getId().getDayOfWeek()))
                .map(r -> new WorkingHoursResponse.Day(DayOfWeek.of(r.getId().getDayOfWeek()), r.isOpen(),
                        r.getOpensAt() == null ? null : r.getOpensAt().format(FORMAT),
                        r.getClosesAt() == null ? null : r.getClosesAt().format(FORMAT)))
                .toList();
        return new WorkingHoursResponse(days, Boolean.TRUE.equals(publicHolidaysClosed));
    }

    /** A stored response written back as a request (the admin edit lays its changes over it). */
    public static WorkingHoursRequest toRequest(WorkingHoursResponse r) {
        if (r == null) {
            return null;
        }
        return new WorkingHoursRequest(r.days().stream()
                .map(d -> new WorkingHoursRequest.Day(d.day(), d.open(), d.opensAt(), d.closesAt())).toList(), r.publicHolidaysClosed());
    }

    private static LocalTime time(String text, String path) {
        if (!HH_MM.matcher(text).matches()) {
            throw invalid(path + " must be HH:mm (24 hours, 00:00 to 23:59).");
        }
        return LocalTime.parse(text);
    }

    private static ApiException invalid(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "WORKING_HOURS_INVALID", message);
    }
}
