package com.kursbul.api.dto.dataexport;

import com.kursbul.api.dto.chat.BlockedProviderResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "Download my data" (KVKK right of access, doc 07 and doc 17): everything Kursbul holds about ONE account that is the
 * account's own, as one JSON file. The field names are part of the contract (documented in doc 17) and change only with
 * {@code formatVersion}. Dates are ISO 8601 (instants in UTC with a {@code Z}, dates as {@code yyyy-MM-dd}); a value that does not
 * exist is {@code null} and a list that is empty is {@code []}, so every key is always present.
 * <p>Never in it: the password hash, any token or token hash, codes, Google / Apple subjects or provider refresh tokens, the token
 * version, account status, the activity log (an internal audit trail, doc 11), or anything about other people's accounts: a
 * provider appears only by its public name, and no applicant, manager or message author of a provider is listed.
 */
public record DataExportResponse(
        int formatVersion,
        Instant exportedAt,
        Account account,
        Profile profile,
        List<Identity> identities,
        List<BranchInterest> branchInterests,
        List<Application> applications,
        List<Consent> consents,
        List<NotificationPreference> notificationPreferences,
        List<Notification> notifications,
        List<ChatThread> chatThreads,
        List<Report> reports,
        List<BlockedProviderResponse> blockedProviders,
        List<Session> sessions,
        List<ProviderMembership> providerMemberships,
        List<Device> devices,
        List<CourseSpaceRead> courseSpaceReads,
        List<SavedCourse> savedCourses,
        List<LinkedStudent> linkedStudents,
        List<CourseJoin> courseJoins) {

    public static final int FORMAT_VERSION = 1;

    /** {@code accountType} is USER, PROVIDER_MANAGER or ADMIN; {@code language} is TR or EN (the language of our emails). */
    public record Account(UUID id, String accountType, String email, Instant emailVerifiedAt, String language, Instant createdAt) {
    }

    public record Profile(String firstName, String lastName, String phone, LocalDate birthDate,
                          String homeCity, String homeDistrict, String homeNeighborhood) {
    }

    /** A way to sign in. {@code provider} is EMAIL_PASSWORD, GOOGLE or APPLE; {@code email} is the login email or the email the provider reported. */
    public record Identity(String provider, String email, Instant createdAt, Instant lastUsedAt) {
    }

    public record BranchInterest(int branchId, String slug, String nameTr, String nameEn) {
    }

    /** One application with the form as it was filled in. There is no separate applicant record: the applicant is part of the application. */
    public record Application(UUID id, String status, UUID courseId, String courseName, String providerName,
                              Applicant applicant, String relationship, Guardian guardian, String notes,
                              Instant healthWarningsAcknowledgedAt, Health health, Tryout tryout,
                              String rejectionReason, String rejectionNote, String removalNote,
                              Instant submittedAt, Instant updatedAt, Instant acceptedAt, Instant finalStatusAt) {
    }

    public record Applicant(String firstName, String lastName, LocalDate birthDate, String gender, String phone, Short grade) {
    }

    public record Guardian(String firstName, String lastName, String phone, String relationship) {
    }

    /** Height and weight (sports only) and the support needs, with the support-needs text decrypted: it is the person's own data. */
    public record Health(Short heightCm, BigDecimal weightKg, boolean hasSupportNeeds, String supportNeedsText) {
    }

    public record Tryout(Instant at, String place, String notes) {
    }

    /** {@code applicationId} is null for the account-level consents (terms, privacy notice). */
    public record Consent(String type, String textVersion, Instant givenAt, Instant withdrawnAt, UUID applicationId) {
    }

    public record NotificationPreference(String type, String channel, boolean enabled) {
    }

    /** {@code payload} holds ids and a status only. */
    public record Notification(UUID id, String type, Map<String, Object> payload, Instant readAt, Instant createdAt) {
    }

    /** A thread with a provider. The provider side is shown by the provider's name only, as in the app: never a manager. */
    public record ChatThread(UUID id, UUID providerId, String providerName, String courseName, String startedBy,
                             Instant blockedByMeAt, Instant lastMessageAt, Instant createdAt, List<Message> messages) {
    }

    /** {@code side} is USER (written by this account) or PROVIDER; {@code senderName} is the provider's name for PROVIDER messages and null for own ones. */
    public record Message(UUID id, String side, String senderName, String body, Instant createdAt) {
    }

    /** A report this account filed. The admin's handling note is internal and not included. */
    public record Report(UUID id, String targetType, UUID targetId, String reason, String status, Instant createdAt) {
    }

    /** An active session (device): metadata only. No IP and no token are stored. */
    public record Session(UUID id, Instant createdAt, Instant lastUsedAt, String deviceLabel, boolean current) {
    }

    /** Role and provider name only: never the provider's applicants, courses' participants or other managers. */
    public record ProviderMembership(UUID providerId, String providerName, String role, Instant joinedAt) {
    }

    /** The account's own "read" marks in a course space: {@code itemType} is ANNOUNCEMENT or EVENT, with the item id and the time. */
    public record CourseSpaceRead(String itemType, UUID itemId, Instant readAt) {
    }

    /** A course the account saved ("Kaydettiklerim"): the id, the name the course has now, when it was saved and whether it is public now ({@code visible}; the list in the app shows only those). It is the account's own data, so hidden ones are listed too. */
    public record SavedCourse(UUID courseId, String courseName, Instant savedAt, boolean visible) {
    }

    /**
     * A student record a kurum keeps that is linked to this account (doc 30): the account is the student's own or the veli's. The kurum's
     * private note and who created the record are not included (the kurum is the data controller; ask the kurum). The provider shows by name only.
     */
    public record LinkedStudent(UUID id, UUID providerId, String providerName, String firstName, String lastName, LocalDate birthDate, String gender,
                                Short schoolGrade, String guardianFirstName, String guardianLastName, String guardianPhone, String guardianEmail,
                                String guardianRelationship, String studentPhone, String studentEmail, String status, String source,
                                boolean appliedViaApp, Instant createdAt, List<StudentEnrolment> enrolments, List<StudentAttendance> attendance, List<StudentDues> dues,
                                List<StudentEquipment> equipment) {
    }

    /**
     * One yoklama row of a {@link LinkedStudent} (doc 32): when (UTC instant), which course and whether the student came. The kurum's note on the
     * row is left out, like the private student note (the kurum is the data controller; ask the kurum).
     */
    public record StudentAttendance(UUID sessionId, UUID courseId, String courseName, Instant heldAt, boolean present) {
    }

    /**
     * One aidat record of a {@link LinkedStudent} (doc 33): which course, which period (null start for a one-time course), the amount, whether it differs
     * from the pre-fill, the payment date and the status (RECORDED or CANCELLED). The kurum's note and the cancel reason are left out, like the other
     * private kurum notes (the kurum is the data controller; ask the kurum).
     */
    public record StudentDues(UUID id, UUID courseId, String courseName, String billingPeriod, LocalDate periodStart, String periodLabel,
                              java.math.BigDecimal amount, boolean differentAmountEntered, LocalDate paidOn, String status) {
    }

    /**
     * One give-out of equipment to a {@link LinkedStudent} (doc 34): the type name, the pieces, whether it comes back, the days and what came back
     * (pieces, how many were lost or damaged, the condition of the latest return). The kurum's note is left out, like the other private kurum notes.
     */
    public record StudentEquipment(UUID id, String itemName, int quantity, boolean returnable, LocalDate givenOn, LocalDate expectedBackOn,
                                   int returnedQuantity, int lostQuantity, int damagedQuantity, LocalDate returnedOn, String returnCondition) {
    }

    /** One course of a {@link LinkedStudent}; {@code endDate} null = still enrolled. */
    public record StudentEnrolment(UUID id, UUID courseId, String courseName, LocalDate startDate, LocalDate endDate, String source) {
    }

    /**
     * A join with a course code (doc 31): the status, the course, the dates and the student details the account entered. {@code courseName} is the
     * name the course has now. The guardian block and the consent versions are the account's own data; the kurum's decision shows as the status and
     * the reject reason.
     */
    public record CourseJoin(UUID id, String status, UUID courseId, String courseName, String providerName, String studentFirstName,
                             String studentLastName, LocalDate studentBirthDate, String studentGender, Short studentGrade, Guardian guardian,
                             String privacyNoticeVersion, String guardianVersion, Instant guardianConsentAt, String rejectReason,
                             Instant createdAt, Instant decidedAt) {
    }

    /** A push registration: platform and dates, never the token. */
    public record Device(String platform, Instant createdAt, Instant lastSeenAt) {
    }
}
