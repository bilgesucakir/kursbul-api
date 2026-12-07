package com.kursbul.api.entity.application;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.application.enums.ApplicantRelationship;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.application.enums.RejectionReason;
import com.kursbul.api.entity.common.UuidEntity;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.course.CourseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * An applicant's request to join a course (doc 12, section 7).
 * <p>Partial unique index for the migration (no duplicate active applications):
 * {@code (course_id, account_id, fold_tr(applicant_first_name), fold_tr(applicant_last_name), applicant_birth_date)
 * WHERE status IN ('SUBMITTED','IN_REVIEW','TRYOUT_PENDING','ACCEPTED')}.
 * <p>{@code course_id} is ON DELETE SET NULL: when a course is deleted the application stays for the user with status COURSE_DELETED.
 * The provider-deletion service deletes applications explicitly before the courses (Q-DM8).
 * <p>Status transitions are enforced in one place, a state machine in the service, not here.
 */
@Entity
@Table(name = "application")
public class ApplicationEntity extends UuidEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private CourseEntity course;

    @Column(name = "course_name_snapshot", nullable = false, length = 150)
    private String courseNameSnapshot;

    @Column(name = "provider_name_snapshot", nullable = false, length = 150)
    private String providerNameSnapshot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ApplicationStatus status;

    @Column(name = "applicant_first_name", nullable = false, length = 100)
    private String applicantFirstName;

    @Column(name = "applicant_last_name", nullable = false, length = 100)
    private String applicantLastName;

    @Column(name = "applicant_birth_date", nullable = false)
    private LocalDate applicantBirthDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "applicant_gender", nullable = false, length = 30)
    private Gender applicantGender;

    /** School grade, 1 to 13 (13 = university). Only for EDUCATION courses (V13). */
    @Column(name = "applicant_grade")
    private Short applicantGrade;

    @Column(name = "applicant_phone", length = 20)
    private String applicantPhone;

    @Enumerated(EnumType.STRING)
    @Column(name = "relationship", nullable = false, length = 30)
    private ApplicantRelationship relationship;

    @Column(name = "guardian_first_name", length = 100)
    private String guardianFirstName;

    @Column(name = "guardian_last_name", length = 100)
    private String guardianLastName;

    @Column(name = "guardian_phone", length = 20)
    private String guardianPhone;

    @Enumerated(EnumType.STRING)
    @Column(name = "guardian_relationship", length = 30)
    private GuardianRelationship guardianRelationship;

    @Column(name = "notes", length = 2000)
    private String notes;

    @Column(name = "health_warnings_acknowledged_at")
    private Instant healthWarningsAcknowledgedAt;

    @Column(name = "tryout_at")
    private Instant tryoutAt;

    @Column(name = "tryout_place", length = 200)
    private String tryoutPlace;

    @Column(name = "tryout_notes", length = 500)
    private String tryoutNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "rejection_reason", length = 30)
    private RejectionReason rejectionReason;

    @Column(name = "rejection_note", length = 500)
    private String rejectionNote;

    @Column(name = "removal_reason_note", length = 500)
    private String removalReasonNote;

    @Column(name = "first_response_at")
    private Instant firstResponseAt;

    /**
     * The first time any manager of the provider opened the application (V26), null = "new". Written only by
     * {@code ApplicationRepository.markSeenByProvider} (once, one statement, no version bump), never by Hibernate. Not who.
     */
    @Column(name = "provider_seen_at", insertable = false, updatable = false)
    private Instant providerSeenAt;

    @Column(name = "final_status_at")
    private Instant finalStatusAt;

    /** When the application became ACCEPTED (V15). Kept after the student leaves or is removed. */
    @Column(name = "accepted_at")
    private Instant acceptedAt;

    @CreationTimestamp
    @Column(name = "submitted_at", nullable = false, updatable = false)
    private Instant submittedAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public String getCourseNameSnapshot() {
        return courseNameSnapshot;
    }

    public void setCourseNameSnapshot(String courseNameSnapshot) {
        this.courseNameSnapshot = courseNameSnapshot;
    }

    public String getProviderNameSnapshot() {
        return providerNameSnapshot;
    }

    public void setProviderNameSnapshot(String providerNameSnapshot) {
        this.providerNameSnapshot = providerNameSnapshot;
    }

    public AccountEntity getAccount() {
        return account;
    }

    public void setAccount(AccountEntity account) {
        this.account = account;
    }

    public ApplicationStatus getStatus() {
        return status;
    }

    public void setStatus(ApplicationStatus status) {
        this.status = status;
    }

    public String getApplicantFirstName() {
        return applicantFirstName;
    }

    public void setApplicantFirstName(String applicantFirstName) {
        this.applicantFirstName = applicantFirstName;
    }

    public String getApplicantLastName() {
        return applicantLastName;
    }

    public void setApplicantLastName(String applicantLastName) {
        this.applicantLastName = applicantLastName;
    }

    public LocalDate getApplicantBirthDate() {
        return applicantBirthDate;
    }

    public void setApplicantBirthDate(LocalDate applicantBirthDate) {
        this.applicantBirthDate = applicantBirthDate;
    }

    public Gender getApplicantGender() {
        return applicantGender;
    }

    public void setApplicantGender(Gender applicantGender) {
        this.applicantGender = applicantGender;
    }

    public Short getApplicantGrade() {
        return applicantGrade;
    }

    public void setApplicantGrade(Short applicantGrade) {
        this.applicantGrade = applicantGrade;
    }

    public String getApplicantPhone() {
        return applicantPhone;
    }

    public void setApplicantPhone(String applicantPhone) {
        this.applicantPhone = applicantPhone;
    }

    public ApplicantRelationship getRelationship() {
        return relationship;
    }

    public void setRelationship(ApplicantRelationship relationship) {
        this.relationship = relationship;
    }

    public String getGuardianFirstName() {
        return guardianFirstName;
    }

    public void setGuardianFirstName(String guardianFirstName) {
        this.guardianFirstName = guardianFirstName;
    }

    public String getGuardianLastName() {
        return guardianLastName;
    }

    public void setGuardianLastName(String guardianLastName) {
        this.guardianLastName = guardianLastName;
    }

    public String getGuardianPhone() {
        return guardianPhone;
    }

    public void setGuardianPhone(String guardianPhone) {
        this.guardianPhone = guardianPhone;
    }

    public GuardianRelationship getGuardianRelationship() {
        return guardianRelationship;
    }

    public void setGuardianRelationship(GuardianRelationship guardianRelationship) {
        this.guardianRelationship = guardianRelationship;
    }

    public String getNotes() {
        return notes;
    }

    public void setNotes(String notes) {
        this.notes = notes;
    }

    public Instant getHealthWarningsAcknowledgedAt() {
        return healthWarningsAcknowledgedAt;
    }

    public void setHealthWarningsAcknowledgedAt(Instant healthWarningsAcknowledgedAt) {
        this.healthWarningsAcknowledgedAt = healthWarningsAcknowledgedAt;
    }

    public Instant getTryoutAt() {
        return tryoutAt;
    }

    public void setTryoutAt(Instant tryoutAt) {
        this.tryoutAt = tryoutAt;
    }

    public String getTryoutPlace() {
        return tryoutPlace;
    }

    public void setTryoutPlace(String tryoutPlace) {
        this.tryoutPlace = tryoutPlace;
    }

    public String getTryoutNotes() {
        return tryoutNotes;
    }

    public void setTryoutNotes(String tryoutNotes) {
        this.tryoutNotes = tryoutNotes;
    }

    public RejectionReason getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(RejectionReason rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    public String getRejectionNote() {
        return rejectionNote;
    }

    public void setRejectionNote(String rejectionNote) {
        this.rejectionNote = rejectionNote;
    }

    public String getRemovalReasonNote() {
        return removalReasonNote;
    }

    public void setRemovalReasonNote(String removalReasonNote) {
        this.removalReasonNote = removalReasonNote;
    }

    public Instant getProviderSeenAt() {
        return providerSeenAt;
    }

    public Instant getFirstResponseAt() {
        return firstResponseAt;
    }

    public void setFirstResponseAt(Instant firstResponseAt) {
        this.firstResponseAt = firstResponseAt;
    }

    public Instant getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(Instant acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public Instant getFinalStatusAt() {
        return finalStatusAt;
    }

    public void setFinalStatusAt(Instant finalStatusAt) {
        this.finalStatusAt = finalStatusAt;
    }

    public Instant getSubmittedAt() {
        return submittedAt;
    }

    public void setSubmittedAt(Instant submittedAt) {
        this.submittedAt = submittedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
