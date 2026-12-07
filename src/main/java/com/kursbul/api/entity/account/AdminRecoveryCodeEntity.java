package com.kursbul.api.entity.account;

import com.kursbul.api.entity.common.CreatedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A one-time recovery code of an admin (V28). Only HMAC-SHA256(TOKEN_PEPPER) of the code is stored. */
@Entity
@Table(name = "admin_recovery_code")
public class AdminRecoveryCodeEntity extends CreatedEntity {

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "code_hash", nullable = false, length = 128, updatable = false)
    private String codeHash;

    @Column(name = "used_at")
    private Instant usedAt;

    protected AdminRecoveryCodeEntity() {
    }

    public AdminRecoveryCodeEntity(UUID accountId, String codeHash) {
        this.accountId = accountId;
        this.codeHash = codeHash;
    }

    public UUID getAccountId() {
        return accountId;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public Instant getUsedAt() {
        return usedAt;
    }

    public void setUsedAt(Instant usedAt) {
        this.usedAt = usedAt;
    }
}
