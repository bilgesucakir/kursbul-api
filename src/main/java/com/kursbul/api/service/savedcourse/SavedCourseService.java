package com.kursbul.api.service.savedcourse;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseIdsResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseResponse;
import java.util.UUID;

/**
 * Saved courses, "Kaydettiklerim" (docs 03, 17): a user saves courses to apply later. Ownership is checked by the controller
 * ({@code @access.isSelf}); the account id of the path is the only account these methods touch. No activity log entry (like
 * read marks).
 */
public interface SavedCourseService {

    /**
     * Saves a course. Idempotent. Only a course that is publicly visible now can be saved; any other id is 404 COURSE_NOT_FOUND,
     * exactly like an unknown one. Over the limit (default 500) is 409 SAVED_COURSES_LIMIT. Rate limited per account.
     */
    void save(UUID accountId, UUID courseId);

    /** Removes a course from the list. Idempotent: 204 also when it was not saved, or the course does not exist. Rate limited per account. */
    void unsave(UUID accountId, UUID courseId);

    /** The saved courses, newest saved first, hidden ones included as {@code available = false}. */
    PageResponse<SavedCourseResponse> list(UUID accountId, int page, int size);

    /** The ids of the saved courses that are publicly visible now. */
    SavedCourseIdsResponse ids(UUID accountId);
}
