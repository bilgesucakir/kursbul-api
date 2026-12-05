package com.kursbul.api.entity.provider;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.AbstractEntity;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * Managers of a provider and their level (doc 12, section 3). PK (provider_id, account_id).
 * <p>Rule (service): at least one OWNER per provider. Q-DM1: one provider per manager account, so UNIQUE (account_id).
 */
@Entity
@Table(name = "provider_member", uniqueConstraints = {@UniqueConstraint(name = "uk_provider_member_account", columnNames = {"account_id"})})
public class ProviderMemberEntity extends AbstractEntity<ProviderMemberId> {

    @EmbeddedId
    private ProviderMemberId id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("providerId")
    @JoinColumn(name = "provider_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @MapsId("accountId")
    @JoinColumn(name = "account_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AccountEntity account;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private ProviderMemberRole role;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Override
    public ProviderMemberId getId() {
        return id;
    }

    public void setId(ProviderMemberId id) {
        this.id = id;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public AccountEntity getAccount() {
        return account;
    }

    public void setAccount(AccountEntity account) {
        this.account = account;
    }

    public ProviderMemberRole getRole() {
        return role;
    }

    public void setRole(ProviderMemberRole role) {
        this.role = role;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
