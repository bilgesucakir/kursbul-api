package com.kursbul.api.entity.account;

import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.common.CreatedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * How an account signs in (doc 12, section 2).
 */
@Entity
@Table(name = "auth_identity", uniqueConstraints = {@UniqueConstraint(name = "uk_auth_identity_method_subject", columnNames = {"method", "subject"})})
public class AuthIdentityEntity extends CreatedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "method", nullable = false, length = 30)
    private AuthMethod method;

    @Column(name = "subject", nullable = false, length = 255)
    private String subject;

    @Column(name = "password_hash", length = 255)
    private String passwordHash;

    /** Email reported by Google / Apple. Null for EMAIL_PASSWORD. */
    @Column(name = "provider_email", columnDefinition = "citext")
    private String providerEmail;

    /** Apple refresh token, encrypted with FieldEncryptor. Never stored in plain text. */
    @Column(name = "provider_refresh_token_enc", length = 1024)
    private String providerRefreshTokenEnc;

    @Column(name = "last_used_at")
    private Instant lastUsedAt;

    public AccountEntity getAccount() {
        return account;
    }

    public void setAccount(AccountEntity account) {
        this.account = account;
    }

    public AuthMethod getMethod() {
        return method;
    }

    public void setMethod(AuthMethod method) {
        this.method = method;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getProviderEmail() {
        return providerEmail;
    }

    public void setProviderEmail(String providerEmail) {
        this.providerEmail = providerEmail;
    }

    public String getProviderRefreshTokenEnc() {
        return providerRefreshTokenEnc;
    }

    public void setProviderRefreshTokenEnc(String providerRefreshTokenEnc) {
        this.providerRefreshTokenEnc = providerRefreshTokenEnc;
    }

    public Instant getLastUsedAt() {
        return lastUsedAt;
    }

    public void setLastUsedAt(Instant lastUsedAt) {
        this.lastUsedAt = lastUsedAt;
    }
}
