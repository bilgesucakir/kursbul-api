package com.kursbul.api.entity.notification;

import com.kursbul.api.entity.common.AbstractEntity;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * "This week's digest was sent" (V39, doc 20): the idempotency row of the weekly {@code NEW_COURSE_MATCH} digest. PK (account_id, week_start). Rows
 * are written by a native insert that ignores a conflict ({@code CourseMatchDigestSentRepository.claim}); they go with the account (database cascade).
 */
@Entity
@Table(name = "course_match_digest_sent")
public class CourseMatchDigestSentEntity extends AbstractEntity<CourseMatchDigestSentId> {

    @EmbeddedId
    private CourseMatchDigestSentId id;

    @Column(name = "course_count", nullable = false)
    private Integer courseCount;

    @Column(name = "sent_at", nullable = false)
    private Instant sentAt;

    @Override
    public CourseMatchDigestSentId getId() {
        return id;
    }

    public Integer getCourseCount() {
        return courseCount;
    }

    public Instant getSentAt() {
        return sentAt;
    }
}
