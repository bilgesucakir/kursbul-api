package com.kursbul.api.service.coursejoin;

import com.kursbul.api.dto.coursejoin.JoinCodeRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeResponse;
import java.util.UUID;

/** The join code of a course, the kurum side (doc 31). OWNER and STAFF of the provider; the writes need the entitlement STUDENT_MANAGEMENT. */
public interface CourseJoinCodeService {

    /** The code of the course (never gated). 404 {@code JOIN_CODE_NOT_FOUND} when there is none or the course is archived. */
    JoinCodeResponse get(UUID providerId, UUID courseId);

    /** Creates the code (a new random one) or changes its end date and switch. 409 {@code COURSE_ARCHIVED}; 400 for a bad end date. */
    JoinCodeResponse put(UUID providerId, UUID courseId, JoinCodeRequest request);

    /** A new random code; the old one stops working at once. The end date and the switch stay. 404 {@code JOIN_CODE_NOT_FOUND} when there is no code yet. */
    JoinCodeResponse renew(UUID providerId, UUID courseId);
}
