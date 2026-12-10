package com.kursbul.api.service.coursejoin;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.AcceptJoinRequest;
import com.kursbul.api.dto.coursejoin.PendingJoinCountResponse;
import com.kursbul.api.dto.coursejoin.ProviderCourseJoinResponse;
import com.kursbul.api.dto.coursejoin.RejectJoinRequest;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import java.util.UUID;

/**
 * The pending joins of a provider, the kurum side (doc 31). OWNER and STAFF of the provider; reads are never gated, accept and reject need the
 * entitlement STUDENT_MANAGEMENT.
 */
public interface ProviderCourseJoinService {

    /** Newest first. {@code courseId} (404 for a foreign course) and {@code status} are optional filters. PENDING rows carry the suggested matches. */
    PageResponse<ProviderCourseJoinResponse> list(UUID providerId, UUID courseId, CourseJoinStatus status, int page, int size);

    ProviderCourseJoinResponse get(UUID providerId, UUID joinId);

    /** The number of joins that wait for an answer (the menu badge). */
    /** Pending joins that have not run out; with a {@code courseId} only that course's (a foreign course is a 404). */
    PendingJoinCountResponse count(UUID providerId, UUID courseId);

    /** PENDING to ACCEPTED: matches or creates the student, opens the enrolment (409 {@code COURSE_FULL}), tells the user. */
    ProviderCourseJoinResponse accept(UUID providerId, UUID joinId, AcceptJoinRequest request);

    /** PENDING to REJECTED with an optional reason shown to the user. */
    ProviderCourseJoinResponse reject(UUID providerId, UUID joinId, RejectJoinRequest request);
}
