package com.kursbul.api.service.attendance;

import com.kursbul.api.dto.attendance.MemberAttendanceResponse;
import java.util.UUID;

/** The yoklama of a course for its member (doc 20, doc 32): only the students linked to the account. 404 {@code COURSE_NOT_FOUND} when the account is no member. */
public interface MemberAttendanceService {

    /** The marks of each own student in the course, newest first, at most {@code size} per student. */
    MemberAttendanceResponse attendance(UUID accountId, UUID courseId, int size);
}
