package com.kursbul.api.dto.attendance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

/**
 * The yoklama of a course as its member sees it (doc 20): one entry per student linked to the account with an open enrolment in the course (an empty
 * list when there is none or the kurum took no yoklama). {@code summary} counts all marks of the student in the course; {@code sessions} are the newest
 * marks first, at most {@code size} of them. The kurum's notes are not shown.
 */
public record MemberAttendanceResponse(UUID courseId, String courseName, List<Student> students) {

    public record Student(UUID studentId, String firstName, String lastName, AttendanceCounts summary, List<Session> sessions) {
    }

    /** {@code heldDate} and {@code heldTime} are the Turkish calendar day and clock of {@code heldAt}. */
    public record Session(UUID sessionId, Instant heldAt, LocalDate heldDate, LocalTime heldTime, boolean present) {
    }
}
