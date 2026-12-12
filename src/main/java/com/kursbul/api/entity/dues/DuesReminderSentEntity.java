package com.kursbul.api.entity.dues;

import com.kursbul.api.entity.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * "This reminder was sent" (V36, doc 33 section 17): the idempotency row of the dues reminder job. PK (enrolment_id, period_start, kind). Rows are written
 * by a native insert that ignores a conflict ({@code DuesReminderSentRepository.claim}); they go with the enrolment (database cascade).
 */
@Entity
@Table(name = "dues_reminder_sent")
public class DuesReminderSentEntity extends AbstractEntity<DuesReminderSentId> {

    @EmbeddedId
    private DuesReminderSentId id;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;

    @Override
    public DuesReminderSentId getId() {
        return id;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
