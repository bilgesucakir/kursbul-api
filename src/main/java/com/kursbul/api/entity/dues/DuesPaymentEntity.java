package com.kursbul.api.entity.dues;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.enums.DuesStatus;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * One dues record (doc 12, doc 33): this student paid this period of this course. {@code billingPeriod} is the course's billing period when the
 * record was made (a snapshot); {@code periodStart} is normalised by the service (see {@code DuesRules}). Unique per student, course, billing
 * period and period start while RECORDED (V33). {@code prefillAmount} is what the form was pre-filled with; {@code differentAmountEntered} is
 * {@code amount != prefillAmount}, always computed by the server.
 */
@Entity
@Table(name = "dues_payment")
public class DuesPaymentEntity extends AuditedEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private CourseEntity course;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private StudentEntity student;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_period", nullable = false, length = 20, updatable = false)
    private BillingPeriod billingPeriod;

    @Column(name = "period_start", nullable = false, updatable = false)
    private LocalDate periodStart;

    /** The last day of a term; null for the other billing periods and when only the start of the term is known. */
    @Column(name = "period_end", updatable = false)
    private LocalDate periodEnd;

    @Column(name = "period_label", length = 60, updatable = false)
    private String periodLabel;

    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(name = "prefill_amount", nullable = false, precision = 10, scale = 2, updatable = false)
    private BigDecimal prefillAmount;

    @Column(name = "different_amount_entered", nullable = false)
    private boolean differentAmountEntered;

    @Column(name = "paid_on", nullable = false)
    private LocalDate paidOn;

    @Column(name = "note", length = 500)
    private String note;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private DuesStatus status = DuesStatus.RECORDED;

    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelled_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity cancelledBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "recorded_by", updatable = false)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity recordedBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity updatedBy;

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

    public StudentEntity getStudent() {
        return student;
    }

    public void setStudent(StudentEntity student) {
        this.student = student;
    }

    public BillingPeriod getBillingPeriod() {
        return billingPeriod;
    }

    public void setBillingPeriod(BillingPeriod billingPeriod) {
        this.billingPeriod = billingPeriod;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public void setPeriodStart(LocalDate periodStart) {
        this.periodStart = periodStart;
    }

    public LocalDate getPeriodEnd() {
        return periodEnd;
    }

    public void setPeriodEnd(LocalDate periodEnd) {
        this.periodEnd = periodEnd;
    }

    public String getPeriodLabel() {
        return periodLabel;
    }

    public void setPeriodLabel(String periodLabel) {
        this.periodLabel = periodLabel;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }

    public BigDecimal getPrefillAmount() {
        return prefillAmount;
    }

    public void setPrefillAmount(BigDecimal prefillAmount) {
        this.prefillAmount = prefillAmount;
    }

    public boolean isDifferentAmountEntered() {
        return differentAmountEntered;
    }

    public void setDifferentAmountEntered(boolean differentAmountEntered) {
        this.differentAmountEntered = differentAmountEntered;
    }

    public LocalDate getPaidOn() {
        return paidOn;
    }

    public void setPaidOn(LocalDate paidOn) {
        this.paidOn = paidOn;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }

    public DuesStatus getStatus() {
        return status;
    }

    public void setStatus(DuesStatus status) {
        this.status = status;
    }

    public String getCancelReason() {
        return cancelReason;
    }

    public void setCancelReason(String cancelReason) {
        this.cancelReason = cancelReason;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public AccountEntity getCancelledBy() {
        return cancelledBy;
    }

    public void setCancelledBy(AccountEntity cancelledBy) {
        this.cancelledBy = cancelledBy;
    }

    public AccountEntity getRecordedBy() {
        return recordedBy;
    }

    public void setRecordedBy(AccountEntity recordedBy) {
        this.recordedBy = recordedBy;
    }

    public AccountEntity getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(AccountEntity updatedBy) {
        this.updatedBy = updatedBy;
    }
}
