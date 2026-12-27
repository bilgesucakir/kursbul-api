package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.CourseEntity;
import java.time.LocalDate;

/** The payment dates of a ONE_TIME course (doc 33 section 18): {@code enabled} false and both dates null when none are set. */
public record DuesWindowResponse(boolean enabled, LocalDate startDate, LocalDate endDate) {

    public static DuesWindowResponse of(CourseEntity c) {
        return new DuesWindowResponse(c.getDuesWindowStart() != null, c.getDuesWindowStart(), c.getDuesWindowEnd());
    }
}
