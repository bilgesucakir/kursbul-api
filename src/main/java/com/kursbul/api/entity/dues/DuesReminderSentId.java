package com.kursbul.api.entity.dues;

import com.kursbul.api.entity.dues.enums.DuesReminderKind;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** Composite primary key of {@link DuesReminderSentEntity}: the enrolment, the first day of the month and the kind. */
@Embeddable
public class DuesReminderSentId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "enrolment_id", nullable = false)
    private UUID enrolmentId;

    @Column(name = "period_start", nullable = false)
    private LocalDate periodStart;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 10)
    private DuesReminderKind kind;

    public DuesReminderSentId() {
    }

    public DuesReminderSentId(UUID enrolmentId, LocalDate periodStart, DuesReminderKind kind) {
        this.enrolmentId = enrolmentId;
        this.periodStart = periodStart;
        this.kind = kind;
    }

    public UUID getEnrolmentId() {
        return enrolmentId;
    }

    public LocalDate getPeriodStart() {
        return periodStart;
    }

    public DuesReminderKind getKind() {
        return kind;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DuesReminderSentId other)) {
            return false;
        }
        return Objects.equals(enrolmentId, other.enrolmentId) && Objects.equals(periodStart, other.periodStart) && kind == other.kind;
    }

    @Override
    public int hashCode() {
        return Objects.hash(enrolmentId, periodStart, kind);
    }
}
