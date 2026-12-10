package com.kursbul.api.dto.course;

import com.kursbul.api.entity.course.enums.CourseStatus;
import java.util.Map;

/**
 * How many courses of the provider are in each status (the tabs of the course list). {@code byStatus} always holds every status (0 when none);
 * {@code total} is their sum. The optional {@code type} filter of the request applies to all numbers.
 */
public record CourseCountsResponse(long total, Map<CourseStatus, Long> byStatus) {
}
