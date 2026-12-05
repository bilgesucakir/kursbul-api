package com.kursbul.api.dto.savedcourse;

import java.util.List;
import java.util.UUID;

/** The ids of the courses an account has saved and that are publicly visible now, newest saved first (the hearts on search results and the map). */
public record SavedCourseIdsResponse(List<UUID> courseIds) {
}
