package com.kursbul.api.dto.application;

import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A row of Kurslarım: an ACCEPTED application with its course ({@code source} APPLICATION), or an open enrolment of a student
 * linked to the account ({@code source} ENROLMENT: accepted join code, matched by the kurum or enrolled by hand). One account
 * with two accepted children gets two rows. {@code applicationId} is null for enrolment rows; {@code studentId} and
 * {@code startDate} are only set for enrolment rows (the student is the account's own linked student).
 */
public record MyCourseResponse(
        UUID applicationId,
        UUID courseId,
        CourseType courseType,
        LessonFormat lessonFormat,
        String courseName,
        UUID providerId,
        String providerName,
        String applicantFirstName,
        String applicantLastName,
        MyCourseSource source,
        UUID studentId,
        LocalDate startDate) {
}
