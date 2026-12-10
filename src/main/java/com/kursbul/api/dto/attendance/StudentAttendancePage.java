package com.kursbul.api.dto.attendance;

import java.util.List;

/**
 * The attendance of one student across the courses of the kurum: {@code summary} counts every mark that matches the filters (not only this page),
 * {@code items} are the marks of the requested page, newest first.
 */
public record StudentAttendancePage(AttendanceCounts summary, List<StudentAttendanceItem> items, int page, int size, long totalElements, int totalPages) {
}
