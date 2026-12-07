package com.kursbul.api.entity.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;

/**
 * The TOTP secret of an admin (V28, docs 13 and 23). 2FA is on only when {@code confirmedAt} is set. The secret is stored
 * encrypted with FieldEncryptor and never leaves the service layer in clear except once, in the enrolment answer.
 */
@Entity
@Table(name = "admin_two_factor")
public class AdminTwoFactorEntity {

    @Id
    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "secret_enc", nullable = false, length = 512)
    private String secretEnc;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    /** The 30-second step of the newest accepted code; a code of this step or an older one is refused. */
    @Column(name = "last_used_step", nullable = false)
    private long lastUsedStep;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected AdminTwoFactorEntity() {
    }

    public AdminTwoFactorEntity(UUID accountId, String secretEnc) {
        this.accountId = accountId;
        this.secretEnc = secretEnc;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getSecretEnc() {
        return secretEnc;
    }

    public void setSecretEnc(String secretEnc) {
        this.secretEnc = secretEnc;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public long getLastUsedStep() {
        return lastUsedStep;
    }

    public void setLastUsedStep(long lastUsedStep) {
        this.lastUsedStep = lastUsedStep;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public boolean isEnabled() {
        return confirmedAt != null;
    }
}
