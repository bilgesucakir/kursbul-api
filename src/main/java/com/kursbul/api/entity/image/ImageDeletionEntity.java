package com.kursbul.api.entity.image;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * A key prefix whose files still have to be deleted from the image storage (doc 25). Rows are written by the database trigger
 * {@code trg_image_queue_deletion} (every deleted image row) and by the upload code (when a row could not be saved after its
 * files were written). The deletion job removes a row once the files are gone; failures stay and are retried.
 */
@Entity
@Table(name = "image_deletion")
public class ImageDeletionEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id", nullable = false, updatable = false)
    private Long id;

    @Column(name = "key_prefix", nullable = false, length = 120)
    private String keyPrefix;

    @Column(name = "queued_at", nullable = false, insertable = false, updatable = false)
    private Instant queuedAt;

    @Column(name = "attempts", nullable = false)
    private Integer attempts = 0;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    public Long getId() {
        return id;
    }

    public String getKeyPrefix() {
        return keyPrefix;
    }

    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    public Instant getQueuedAt() {
        return queuedAt;
    }

    public Integer getAttempts() {
        return attempts;
    }

    public void setAttempts(Integer attempts) {
        this.attempts = attempts;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(Instant lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }
}
