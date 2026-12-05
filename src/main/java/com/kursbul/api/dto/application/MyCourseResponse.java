package com.kursbul.api.dto.application;

import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.UUID;

/** A row of Kurslarım: an ACCEPTED application with the course it is for. One account with two accepted children gets two rows. */
public record MyCourseResponse(
        UUID applicationId,
        UUID courseId,
        CourseType courseType,
        LessonFormat lessonFormat,
        String courseName,
        String providerName,
        String applicantFirstName,
        String applicantLastName) {
}
