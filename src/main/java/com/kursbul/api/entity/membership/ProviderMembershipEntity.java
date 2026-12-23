package com.kursbul.api.entity.membership;

import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipStatus;
import com.kursbul.api.entity.plan.PlanEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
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
 * A membership bought in a store (doc 27, doc 12 section 12). The free period is not a row. One original store
 * transaction belongs to one provider (unique per source).
 */
@Entity
@Table(name = "provider_membership")
public class ProviderMembershipEntity extends AuditedEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private PlanEntity plan;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 20)
    private MembershipSource source;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private MembershipStatus status;

    /** The payer (doc 09 Q58). Null until the owner attaches the purchase in the app, and after the payer's account is deleted. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "purchased_by_account_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private AccountEntity purchasedBy;

    @Column(name = "store_original_transaction_id", nullable = false, length = 100)
    private String storeOriginalTransactionId;

    @Column(name = "store_product_id", nullable = false, length = 100)
    private String storeProductId;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "grace_expires_at")
    private Instant graceExpiresAt;

    @Column(name = "auto_renew", nullable = false)
    private boolean autoRenew = true;

    /** The current store period is the plan's free trial (the first month, no payment yet; doc 27). */
    @Column(name = "free_trial", nullable = false)
    private boolean freeTrial;

    /** The signed date of the newest store event applied; older events are ignored. */
    @Column(name = "last_signed_at")
    private Instant lastSignedAt;

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public PlanEntity getPlan() {
        return plan;
    }

    public void setPlan(PlanEntity plan) {
        this.plan = plan;
    }

    public MembershipSource getSource() {
        return source;
    }

    public void setSource(MembershipSource source) {
        this.source = source;
    }

    public MembershipStatus getStatus() {
        return status;
    }

    public void setStatus(MembershipStatus status) {
        this.status = status;
    }

    public AccountEntity getPurchasedBy() {
        return purchasedBy;
    }

    public void setPurchasedBy(AccountEntity purchasedBy) {
        this.purchasedBy = purchasedBy;
    }

    public String getStoreOriginalTransactionId() {
        return storeOriginalTransactionId;
    }

    public void setStoreOriginalTransactionId(String storeOriginalTransactionId) {
        this.storeOriginalTransactionId = storeOriginalTransactionId;
    }

    public String getStoreProductId() {
        return storeProductId;
    }

    public void setStoreProductId(String storeProductId) {
        this.storeProductId = storeProductId;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(Instant startsAt) {
        this.startsAt = startsAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getGraceExpiresAt() {
        return graceExpiresAt;
    }

    public void setGraceExpiresAt(Instant graceExpiresAt) {
        this.graceExpiresAt = graceExpiresAt;
    }

    public boolean isAutoRenew() {
        return autoRenew;
    }

    public void setAutoRenew(boolean autoRenew) {
        this.autoRenew = autoRenew;
    }

    public boolean isFreeTrial() {
        return freeTrial;
    }

    public void setFreeTrial(boolean freeTrial) {
        this.freeTrial = freeTrial;
    }

    public Instant getLastSignedAt() {
        return lastSignedAt;
    }

    public void setLastSignedAt(Instant lastSignedAt) {
        this.lastSignedAt = lastSignedAt;
    }
}
