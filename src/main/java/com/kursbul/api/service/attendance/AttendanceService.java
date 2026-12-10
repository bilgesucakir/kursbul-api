package com.kursbul.api.service.attendance;

import com.kursbul.api.dto.attendance.AttendanceCounts;
import com.kursbul.api.dto.attendance.AttendanceCreateRequest;
import com.kursbul.api.dto.attendance.AttendanceResponse;
import com.kursbul.api.dto.attendance.AttendanceSummaryResponse;
import com.kursbul.api.dto.attendance.AttendanceUpdateRequest;
import com.kursbul.api.dto.attendance.RosterResponse;
import com.kursbul.api.dto.attendance.StudentAttendancePage;
import com.kursbul.api.dto.common.PageResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The yoklamas of a course (doc 32), for the managers of its provider (OWNER and STAFF, checked by the controller). Reads are always open;
 * create, update and delete need the entitlement {@code ATTENDANCE} (403 {@code PLAN_FEATURE_NOT_INCLUDED} while enforcement is on and the plan
 * lacks it). The course is looked up together with the provider of the path and the session together with the course of the path (a foreign
 * one is a 404); so is a student (404 {@code STUDENT_NOT_FOUND}).
 */
public interface AttendanceService {

    /** The students with an enrolment open on the Turkish day of {@code at} (null = now), sorted by name. */
    RosterResponse roster(UUID providerId, UUID courseId, Instant at);

    AttendanceResponse create(UUID providerId, UUID courseId, AttendanceCreateRequest request);

    /**
     * Newest first; {@code from} / {@code to} are Turkish calendar days, both ends included, both optional. {@code studentId} (optional, a student
     * of the provider) keeps only the yoklamas that hold a mark of that student and fills {@code studentPresent}.
     */
    PageResponse<AttendanceSummaryResponse> list(UUID providerId, UUID courseId, UUID studentId, LocalDate from, LocalDate to, int page, int size);

    /** The counts of the course in the range (all students, or only {@code studentId}). */
    AttendanceCounts summary(UUID providerId, UUID courseId, UUID studentId, LocalDate from, LocalDate to);

    /**
     * The marks of one student across the courses of the provider (optionally one course), newest first, with the counts of all matching marks.
     * 404 {@code STUDENT_NOT_FOUND} for a student of another kurum, 404 {@code COURSE_NOT_FOUND} for a foreign {@code courseId}.
     */
    StudentAttendancePage studentAttendance(UUID providerId, UUID studentId, UUID courseId, LocalDate from, LocalDate to, int page, int size);

    AttendanceResponse get(UUID providerId, UUID courseId, UUID sessionId);

    AttendanceResponse update(UUID providerId, UUID courseId, UUID sessionId, AttendanceUpdateRequest request);

    void delete(UUID providerId, UUID courseId, UUID sessionId);
}
