package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import java.util.Map;
import java.util.UUID;

/**
 * The admin course view (admin panel 3.5): the course as its provider sees it (every field, the hold and its note) plus where it belongs and
 * counts only. The applications and the accepted members are read through {@code GET /admin/applications?courseId=} (filter {@code status=ACCEPTED}
 * for the members); no message text is part of this view.
 */
public record AdminCourseDetail(CourseResponse course, UUID providerId, String providerName, boolean providerActive, boolean publiclyVisible,
                                Counts counts) {

    /** {@code applications} has every status (zero when none); {@code savedBy} and {@code conversations} are plain numbers. */
    public record Counts(Map<ApplicationStatus, Long> applications, long applicationsTotal, long savedBy, long conversations) {
    }
}
