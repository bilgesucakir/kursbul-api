package com.kursbul.api.entity.student;

import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.common.UuidEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.student.enums.StudentSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * A student in a course (doc 12, doc 30). {@code endDate} null = still enrolled (open). At most one open enrolment per course and
 * student (partial unique index of V29).
 */
@Entity
@Table(name = "course_enrolment")
public class CourseEnrolmentEntity extends UuidEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseEntity course;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private StudentEntity student;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20, updatable = false)
    private StudentSource source;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "application_id", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private ApplicationEntity application;

    @Column(name = "first_dues_period_start")
    private LocalDate firstDuesPeriodStart;

    /** The student's own aidat amount (doc 33, Q-R); null = the course's regular price. Set and removed by the kurum, never by a request of the student. */
    @Column(name = "personal_amount", precision = 10, scale = 2)
    private BigDecimal personalAmount;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public StudentEntity getStudent() {
        return student;
    }

    public void setStudent(StudentEntity student) {
        this.student = student;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public boolean isOpen() {
        return endDate == null;
    }

    public StudentSource getSource() {
        return source;
    }

    public void setSource(StudentSource source) {
        this.source = source;
    }

    public ApplicationEntity getApplication() {
        return application;
    }

    public void setApplication(ApplicationEntity application) {
        this.application = application;
    }

    public LocalDate getFirstDuesPeriodStart() {
        return firstDuesPeriodStart;
    }

    public void setFirstDuesPeriodStart(LocalDate firstDuesPeriodStart) {
        this.firstDuesPeriodStart = firstDuesPeriodStart;
    }

    public BigDecimal getPersonalAmount() {
        return personalAmount;
    }

    public void setPersonalAmount(BigDecimal personalAmount) {
        this.personalAmount = personalAmount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
