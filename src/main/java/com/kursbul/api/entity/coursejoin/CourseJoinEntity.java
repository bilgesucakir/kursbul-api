package com.kursbul.api.entity.coursejoin;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.UuidEntity;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.entity.student.StudentEntity;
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
 * An account's request to join a course with its join code, for one student (doc 12, doc 31). No health data, no notes. Deleted with
 * the account and with the course. Partial unique index: one PENDING row per course, account, folded names and birth date.
 */
@Entity
@Table(name = "course_join")
public class CourseJoinEntity extends UuidEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseEntity course;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CourseJoinStatus status = CourseJoinStatus.PENDING;

    @Column(name = "student_first_name", nullable = false, length = 100)
    private String studentFirstName;

    @Column(name = "student_last_name", nullable = false, length = 100)
    private String studentLastName;

    @Column(name = "student_birth_date", nullable = false)
    private LocalDate studentBirthDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "student_gender", length = 30)
    private Gender studentGender;

    @Column(name = "student_grade")
    private Short studentGrade;

    @Column(name = "guardian_first_name", length = 100)
    private String guardianFirstName;

    @Column(name = "guardian_last_name", length = 100)
    private String guardianLastName;

    @Column(name = "guardian_phone", length = 20)
    private String guardianPhone;

    @Enumerated(EnumType.STRING)
    @Column(name = "guardian_relationship", length = 30)
    private GuardianRelationship guardianRelationship;

    @Column(name = "privacy_notice_version", nullable = false, length = 20)
    private String privacyNoticeVersion;

    @Column(name = "guardian_version", length = 20)
    private String guardianVersion;

    @Column(name = "guardian_consent_at")
    private Instant guardianConsentAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private StudentEntity student;

    @Column(name = "reject_reason", length = 500)
    private String rejectReason;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "decided_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Integer getVersion() {
        return version;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public AccountEntity getAccount() {
        return account;
    }

    public void setAccount(AccountEntity account) {
        this.account = account;
    }

    public CourseJoinStatus getStatus() {
        return status;
    }

    public void setStatus(CourseJoinStatus status) {
        this.status = status;
    }

    public String getStudentFirstName() {
        return studentFirstName;
    }

    public void setStudentFirstName(String studentFirstName) {
        this.studentFirstName = studentFirstName;
    }

    public String getStudentLastName() {
        return studentLastName;
    }

    public void setStudentLastName(String studentLastName) {
        this.studentLastName = studentLastName;
    }

    public LocalDate getStudentBirthDate() {
        return studentBirthDate;
    }

    public void setStudentBirthDate(LocalDate studentBirthDate) {
        this.studentBirthDate = studentBirthDate;
    }

    public Gender getStudentGender() {
        return studentGender;
    }

    public void setStudentGender(Gender studentGender) {
        this.studentGender = studentGender;
    }

    public Short getStudentGrade() {
        return studentGrade;
    }

    public void setStudentGrade(Short studentGrade) {
        this.studentGrade = studentGrade;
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

    public String getPrivacyNoticeVersion() {
        return privacyNoticeVersion;
    }

    public void setPrivacyNoticeVersion(String privacyNoticeVersion) {
        this.privacyNoticeVersion = privacyNoticeVersion;
    }

    public String getGuardianVersion() {
        return guardianVersion;
    }

    public void setGuardianVersion(String guardianVersion) {
        this.guardianVersion = guardianVersion;
    }

    public Instant getGuardianConsentAt() {
        return guardianConsentAt;
    }

    public void setGuardianConsentAt(Instant guardianConsentAt) {
        this.guardianConsentAt = guardianConsentAt;
    }

    public StudentEntity getStudent() {
        return student;
    }

    public void setStudent(StudentEntity student) {
        this.student = student;
    }

    public String getRejectReason() {
        return rejectReason;
    }

    public void setRejectReason(String rejectReason) {
        this.rejectReason = rejectReason;
    }

    public AccountEntity getDecidedBy() {
        return decidedBy;
    }

    public void setDecidedBy(AccountEntity decidedBy) {
        this.decidedBy = decidedBy;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }

    public void setDecidedAt(Instant decidedAt) {
        this.decidedAt = decidedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
