package com.kursbul.api.entity.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/** Composite primary key of {@link CourseMatchDigestSentEntity}: the account and the Monday of the week. */
@Embeddable
public class CourseMatchDigestSentId implements Serializable {

    private static final long serialVersionUID = 1L;

    @Column(name = "account_id", nullable = false)
    private UUID accountId;

    @Column(name = "week_start", nullable = false)
    private LocalDate weekStart;

    public CourseMatchDigestSentId() {
    }

    public CourseMatchDigestSentId(UUID accountId, LocalDate weekStart) {
        this.accountId = accountId;
        this.weekStart = weekStart;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public LocalDate getWeekStart() {
        return weekStart;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof CourseMatchDigestSentId other)) {
            return false;
        }
        return Objects.equals(accountId, other.accountId) && Objects.equals(weekStart, other.weekStart);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, weekStart);
    }
}
