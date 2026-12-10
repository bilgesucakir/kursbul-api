package com.kursbul.api.dto.coursejoin;

import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * One join as the kurum sees it: who asked (the account's display name), the student details entered, and for a PENDING join the suggested
 * matches among the students of the provider. {@code studentId} is the matched or created student once ACCEPTED. {@code expiresAt} is
 * {@code createdAt} + the pending time ({@code kursbul.course-joins.pending-ttl}, 30 days) for a PENDING join, else null (as on the user side).
 */
public record ProviderCourseJoinResponse(UUID id, UUID courseId, String courseName, CourseJoinStatus status,
                                         String requesterName, String studentFirstName, String studentLastName, LocalDate studentBirthDate,
                                         int studentAge, Gender studentGender, Short studentGrade, Guardian guardian,
                                         UUID studentId, String rejectReason, Instant createdAt, Instant decidedAt,
                                         Instant expiresAt, List<SuggestedMatch> suggestedMatches) {

    public record Guardian(String firstName, String lastName, String phone, GuardianRelationship relationship) {
    }

    /**
     * An existing student that may be the same person. {@code matchedBy}: NAME_AND_BIRTH_DATE, GUARDIAN_PHONE, ACCOUNT_EMAIL.
     * {@code matchable} is false for a student linked to another account (one account per student, Q-N) and for a passive student;
     * {@code linkedToAccount} says whether any account is linked.
     */
    public record SuggestedMatch(UUID studentId, String firstName, String lastName, LocalDate birthDate, String status, List<String> matchedBy,
                                 boolean linkedToAccount, boolean matchable) {
    }
}
