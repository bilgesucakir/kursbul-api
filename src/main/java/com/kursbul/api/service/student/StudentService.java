package com.kursbul.api.service.student;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.student.EndEnrolmentRequest;
import com.kursbul.api.dto.student.EnrolRequest;
import com.kursbul.api.dto.student.EnrolmentResponse;
import com.kursbul.api.dto.student.EnrolmentUpdateRequest;
import com.kursbul.api.dto.student.StudentCreateRequest;
import com.kursbul.api.dto.student.StudentListSort;
import com.kursbul.api.dto.student.StudentCountsResponse;
import com.kursbul.api.dto.student.StudentResponse;
import com.kursbul.api.dto.student.StudentStatusRequest;
import com.kursbul.api.dto.student.StudentSummaryResponse;
import com.kursbul.api.dto.student.StudentUpdateRequest;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
import java.util.UUID;

/**
 * The students of a provider (doc 30), for its managers (OWNER and STAFF, checked by the controller). Reads are always open; every write
 * needs the entitlement {@code STUDENT_MANAGEMENT} (403 {@code PLAN_FEATURE_NOT_INCLUDED} while enforcement is on and the plan lacks it).
 * Every student and course is looked up together with the provider of the path (another provider's is a 404).
 */
public interface StudentService {

    PageResponse<StudentSummaryResponse> list(UUID providerId, UUID courseId, StudentStatus status, StudentSource source, Boolean appliedViaApp,
                                              String q, StudentListSort sort, int page, int size);

    /** Students per status (ACTIVE, PASSIVE, zeros included): the numbers of the list tabs, with the list filters except the status. */
    StudentCountsResponse counts(UUID providerId, UUID courseId, StudentSource source, Boolean appliedViaApp, String q);

    StudentResponse get(UUID providerId, UUID studentId);

    /** A MANUAL student (appliedViaApp false), optionally enrolled in courses at once. */
    StudentResponse create(UUID providerId, StudentCreateRequest request);

    StudentResponse update(UUID providerId, UUID studentId, StudentUpdateRequest request);

    /** PASSIVE ends the open enrolments (409 when one of them came from an application); ACTIVE reopens the student without enrolments. */
    StudentResponse changeStatus(UUID providerId, UUID studentId, StudentStatusRequest request);

    /** Only a MANUAL student; the enrolments go with it. */
    void delete(UUID providerId, UUID studentId);

    EnrolmentResponse enrol(UUID providerId, UUID studentId, EnrolRequest request);

    /** Not for an enrolment that came from an application: that one ends through the application's remove (or the student's leave). */
    EnrolmentResponse endEnrolment(UUID providerId, UUID studentId, UUID enrolmentId, EndEnrolmentRequest request);

    EnrolmentResponse updateEnrolment(UUID providerId, UUID studentId, UUID enrolmentId, EnrolmentUpdateRequest request);
}
