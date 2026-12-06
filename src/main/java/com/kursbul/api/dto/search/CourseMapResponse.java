package com.kursbul.api.dto.search;

import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The answer of {@code GET /api/v1/courses/map} (doc 18): pins, each with the courses that share its coordinate.
 *
 * @param pins      at most 300 by default (`kursbul.map.max-pins`)
 * @param truncated true when the result was cut at 300 pins or 1000 courses (zoom in or add filters)
 */
public record CourseMapResponse(List<Pin> pins, int pinCount, int courseCount, boolean truncated) {

    /**
     * One map pin: the exact point of venues that show their address. {@code courseCount} is the number of courses at this pin (among
     * the courses of this answer); {@code courses} lists the first {@value #MAX_COURSES_PER_PIN} of them.
     */
    public record Pin(double lat, double lng, int courseCount, List<MapCourse> courses) {
        public static final int MAX_COURSES_PER_PIN = 10;
    }

    /** A course in a pin: enough for a list row; the rest is on the course page. {@code monthlyPrice} as on the search card. */
    public record MapCourse(UUID id, String name, String providerName, CourseType type, NamedRefResponse branch,
                            String customBranchName, boolean free, BigDecimal monthlyPrice, String thumbnailUrl) {
    }
}
