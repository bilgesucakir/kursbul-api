package com.kursbul.api.dto.savedcourse;

import com.kursbul.api.dto.search.CourseCardResponse;
import java.time.Instant;

/**
 * One entry of "Kaydettiklerim" (doc 17): the same card the public search returns, and when the account saved it. A course that is
 * not publicly visible is not in the list at all, so a card never shows more than the public search would.
 */
public record SavedCourseResponse(Instant savedAt, CourseCardResponse card) {
}
