package com.kursbul.api.entity.stats;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.CreatedEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.stats.enums.ExportKind;
import com.kursbul.api.entity.stats.enums.ExportStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Excel / PDF export requests (doc 12, section 13). Files are kept 24 h in R2, then deleted (Q-DM6).
 */
@Entity
@Table(name = "export_job")
public class ExportJobEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 30)
    private ExportKind kind;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private CourseEntity course;

    @Column(name = "include_health", nullable = false)
    private Boolean includeHealth = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private ExportStatus status;

    @Column(name = "storage_key", length = 255)
    private String storageKey;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public AccountEntity getRequestedBy() {
        return requestedBy;
    }

    public void setRequestedBy(AccountEntity requestedBy) {
        this.requestedBy = requestedBy;
    }

    public ExportKind getKind() {
        return kind;
    }

    public void setKind(ExportKind kind) {
        this.kind = kind;
    }

    public CourseEntity getCourse() {
        return course;
    }

    public void setCourse(CourseEntity course) {
        this.course = course;
    }

    public Boolean getIncludeHealth() {
        return includeHealth;
    }

    public void setIncludeHealth(Boolean includeHealth) {
        this.includeHealth = includeHealth;
    }

    public ExportStatus getStatus() {
        return status;
    }

    public void setStatus(ExportStatus status) {
        this.status = status;
    }

    public String getStorageKey() {
        return storageKey;
    }

    public void setStorageKey(String storageKey) {
        this.storageKey = storageKey;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(Instant completedAt) {
        this.completedAt = completedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }
}
