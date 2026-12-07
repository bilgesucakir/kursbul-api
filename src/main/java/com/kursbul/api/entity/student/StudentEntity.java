package com.kursbul.api.entity.student;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.application.enums.GuardianRelationship;
import com.kursbul.api.entity.common.UuidEntity;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.student.enums.StudentSource;
import com.kursbul.api.entity.student.enums.StudentStatus;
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
 * A student of one provider (doc 12, doc 30). {@code appliedViaApp} and {@code source} are set when the row is created and have no
 * setter after that, so no code path can change them (the database keeps the pair in step: applied_via_app = source APPLICATION).
 * No health data lives here (doc 29 Q-F).
 */
@Entity
@Table(name = "student")
public class StudentEntity extends UuidEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @Column(name = "first_name", nullable = false, length = 100)
    private String firstName;

    @Column(name = "last_name", nullable = false, length = 100)
    private String lastName;

    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", length = 30)
    private Gender gender;

    /** 1 to 13 (13 = university), like the application. */
    @Column(name = "school_grade")
    private Short schoolGrade;

    @Column(name = "guardian_first_name", length = 100)
    private String guardianFirstName;

    @Column(name = "guardian_last_name", length = 100)
    private String guardianLastName;

    @Column(name = "guardian_phone", length = 20)
    private String guardianPhone;

    @Column(name = "guardian_email", length = 254)
    private String guardianEmail;

    @Enumerated(EnumType.STRING)
    @Column(name = "guardian_relationship", length = 30)
    private GuardianRelationship guardianRelationship;

    @Column(name = "student_phone", length = 20)
    private String studentPhone;

    @Column(name = "student_email", length = 254)
    private String studentEmail;

    @Column(name = "note", length = 1000)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private StudentStatus status = StudentStatus.ACTIVE;

    @Column(name = "applied_via_app", nullable = false, updatable = false)
    private boolean appliedViaApp;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20, updatable = false)
    private StudentSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "linked_account_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity linkedAccount;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public Gender getGender() {
        return gender;
    }

    public void setGender(Gender gender) {
        this.gender = gender;
    }

    public Short getSchoolGrade() {
        return schoolGrade;
    }

    public void setSchoolGrade(Short schoolGrade) {
        this.schoolGrade = schoolGrade;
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

    public String getGuardianEmail() {
        return guardianEmail;
    }

    public void setGuardianEmail(String guardianEmail) {
        this.guardianEmail = guardianEmail;
    }

    public GuardianRelationship getGuardianRelationship() {
        return guardianRelationship;
    }

    public void setGuardianRelationship(GuardianRelationship guardianRelationship) {
        this.guardianRelationship = guardianRelationship;
    }

    public String getStudentPhone() {
        return studentPhone;
    }

    public void setStudentPhone(String studentPhone) {
        this.studentPhone = studentPhone;
    }

    public String getStudentEmail() {
        return studentEmail;
    }

    public void setStudentEmail(String studentEmail) {
        this.studentEmail = studentEmail;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public StudentStatus getStatus() {
        return status;
    }

    public void setStatus(StudentStatus status) {
        this.status = status;
    }

    public boolean isAppliedViaApp() {
        return appliedViaApp;
    }

    public StudentSource getSource() {
        return source;
    }

    /** Sets the origin of a NEW student: source and the flag together (true only for APPLICATION). Not callable on a saved row's behalf: the columns are not updatable. */
    public void setOrigin(StudentSource source) {
        this.source = source;
        this.appliedViaApp = source == StudentSource.APPLICATION;
    }

    public AccountEntity getLinkedAccount() {
        return linkedAccount;
    }

    public void setLinkedAccount(AccountEntity linkedAccount) {
        this.linkedAccount = linkedAccount;
    }

    public AccountEntity getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(AccountEntity createdBy) {
        this.createdBy = createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
