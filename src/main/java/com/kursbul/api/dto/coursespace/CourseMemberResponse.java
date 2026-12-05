package com.kursbul.api.dto.coursespace;

import java.time.Instant;
import java.util.UUID;

/**
 * A member of a course space as the provider's staff sees it: the applicant (the student), not the account behind the
 * application. Never an email, phone or account id. {@code acceptedAt} is the moment the provider
 * accepted the application (its {@code accepted_at}, V15). To remove a member use the application's
 * {@code remove} action with {@code applicationId} (doc 19).
 */
public record CourseMemberResponse(UUID applicationId, String applicantFirstName, String applicantLastName, Instant acceptedAt) {
}
