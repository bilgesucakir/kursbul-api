package com.kursbul.api.service.student;

import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.application.ApplicationEntity;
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
}
