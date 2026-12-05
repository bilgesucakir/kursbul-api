package com.kursbul.api.service.search;

import com.kursbul.api.dto.search.PublicCourseResponse;
import java.util.UUID;

/**
 * The public page of one course (doc 18). A course that is not public (draft, archived, provider not active) answers
 * exactly like one that does not exist: 404 COURSE_NOT_FOUND, so existence is not leaked.
 */
public interface PublicCourseService {

    PublicCourseResponse get(UUID courseId);
}
