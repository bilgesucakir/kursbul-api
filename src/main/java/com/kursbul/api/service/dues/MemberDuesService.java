package com.kursbul.api.service.dues;

import com.kursbul.api.dto.dues.MemberDuesResponse;
import java.util.UUID;

/** The aidat of a course for its member (doc 20, doc 33): only the students linked to the account. 404 {@code COURSE_NOT_FOUND} when the account is no member. */
public interface MemberDuesService {

    MemberDuesResponse dues(UUID accountId, UUID courseId);
}
