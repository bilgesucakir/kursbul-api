package com.kursbul.api.service.student;

import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.StudentEntity;
import java.util.UUID;

/**
 * The student and enrolment that follow an application (doc 30, "Application hooks"). Both methods join the caller's transaction and run
 * whatever the plan of the provider is, so the data is ready when the provider upgrades.
 */
public interface StudentEnrolmentService {

    /**
     * The application just became ACCEPTED: finds the student of the same provider, account, first and last name (case and Turkish letters
     * ignored) and birth date, or creates it from the application, links the account, and opens an enrolment in the course
     * (source APPLICATION). A PASSIVE student that is found becomes ACTIVE again.
     */
    void openForAcceptedApplication(ApplicationEntity application, UUID actorAccountId, ActorRole actorRole);

    /** An accepted application ended (LEFT or REMOVED): ends the enrolment it opened, today. Nothing to do when there is none. */
    void closeForEndedApplication(ApplicationEntity application, UUID actorAccountId, ActorRole actorRole);

    /**
     * A pending join was accepted (doc 31): opens an enrolment of the student in the course (start today, source JOIN_CODE), unless the student
     * already has an open one there. The places taken are the open enrolments (Q-B): 409 {@code COURSE_FULL} when none is free (the course row is
     * locked while counting). Joins the caller's transaction.
     *
     * @param keepDiscountedPrice store the course's discounted price (İndirim) as the enrolment's personal aidat amount (doc 33); 409 {@code NO_ACTIVE_DISCOUNT}
     *                             when the course has no active discount; ignored when the student is already enrolled
     * @return true when an enrolment was opened, false when the student was already enrolled
     */
    boolean openForAcceptedJoin(CourseEntity course, StudentEntity student, UUID actorAccountId, ActorRole actorRole, boolean keepDiscountedPrice);
}
