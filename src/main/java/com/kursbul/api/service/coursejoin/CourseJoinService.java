package com.kursbul.api.service.coursejoin;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.coursejoin.CourseJoinRequest;
import com.kursbul.api.dto.coursejoin.CourseJoinResponse;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeLookupResponse;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import java.util.UUID;

/** Joining a course with a code, the user side (doc 31). The controller lets in the account itself only. */
public interface CourseJoinService {

    /** Which course the code opens, and the fields the form needs. A wrong, expired or disabled code is one generic 404 {@code JOIN_CODE_NOT_FOUND}. */
    JoinCodeLookupResponse lookup(UUID accountId, JoinCodeLookupRequest request, String ip);

    /** Creates a PENDING join (201). */
    CourseJoinResponse create(UUID accountId, CourseJoinRequest request, String ip);

    PageResponse<CourseJoinResponse> list(UUID accountId, CourseJoinStatus status, int page, int size);

    CourseJoinResponse get(UUID accountId, UUID joinId);

    /** PENDING to WITHDRAWN. */
    CourseJoinResponse withdraw(UUID accountId, UUID joinId);
}
