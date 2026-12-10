package com.kursbul.api.dto.student;

import com.kursbul.api.entity.student.enums.StudentStatus;
import java.util.Map;

/**
 * How many students of the provider are in each status (the tabs of the student list). {@code byStatus} always holds every status (0 when none);
 * {@code total} is their sum. The filters of the request (course, source, appliedViaApp, q) apply to all numbers; there is no status filter.
 */
public record StudentCountsResponse(long total, Map<StudentStatus, Long> byStatus) {
}
