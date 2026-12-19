package com.kursbul.api.service.coursespace.support;

import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.repository.student.CourseEnrolmentRepository;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Who is a member of a course (doc 20, doc 31): an account with an ACCEPTED application to it, or linked to a student with an open enrolment in it.
 * Anyone else gets the same 404 {@code COURSE_NOT_FOUND} as for a course that does not exist. {@link #ownEnrolments} are the open enrolments of the
 * students linked to the account: the only students a member may ever see data of.
 */
@Component
public class CourseMembership {

    private final ApplicationRepository applications;
    private final CourseEnrolmentRepository enrolments;

    public CourseMembership(ApplicationRepository applications, CourseEnrolmentRepository enrolments) {
        this.applications = applications;
        this.enrolments = enrolments;
    }

    public void require(UUID accountId, UUID courseId) {
        if (!applications.existsByAccount_IdAndCourse_IdAndStatus(accountId, courseId, ApplicationStatus.ACCEPTED)
                && !enrolments.existsOpenOfLinkedAccount(courseId, accountId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
    }

    /** The open enrolments in the course of the students linked to the account (404 first when the account is no member), one per student, by name. */
    public List<CourseEnrolmentEntity> ownEnrolments(UUID accountId, UUID courseId) {
        require(accountId, courseId);
        return enrolments.findOpenOfLinkedAccountInCourse(courseId, accountId);
    }
}
