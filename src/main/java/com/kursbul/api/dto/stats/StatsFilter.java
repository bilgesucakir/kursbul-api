package com.kursbul.api.dto.stats;

import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.UUID;

/** The optional filters of the stats requests. A {@code courseId} that is not the provider's own course is a 404. */
public record StatsFilter(CourseType type, LessonFormat lessonFormat, UUID courseId) {
}
