package com.kursbul.api.dto.attendance;

/**
 * Counts of yoklama marks. {@code presentCount} and {@code absentCount} count marks of students (one student in one yoklama is one mark).
 * {@code sessionCount} is the number of yoklamas that were counted: all yoklamas of the course in the range for a course summary, the yoklamas the
 * student has a mark in for a student summary (so {@code presentCount + absentCount == sessionCount} there).
 */
public record AttendanceCounts(long sessionCount, long presentCount, long absentCount) {
}
