package com.kursbul.api.service.membership;

import com.kursbul.api.dto.membership.MembershipResponse;
import java.util.UUID;

/**
 * The membership state of a provider (docs/27-api-membership.md): ACTIVE until Y (on STARTER or PRO, possibly in its free trial), GRACE, or NONE.
 * The free period is computed from {@code provider.created_at}, a paid membership is a row of {@code provider_membership}.
 */
public interface MembershipService {

    /** The state now. Never applies {@code kursbul.membership.enforce} (that is a rule of the gates, not a fact). */
    MembershipSnapshot snapshot(UUID providerId);

    /** What the endpoint answers to a manager of the provider (the controller already checked that). */
    MembershipResponse get(UUID providerId);

    /**
     * The publishing gate: throws 403 {@code MEMBERSHIP_REQUIRED} when the rules are on and the provider has neither a free
     * period nor a running membership. Does nothing while {@code kursbul.membership.enforce} is off.
     */
    void requirePublishing(UUID providerId);

    /**
     * Doc 09 Q58 (working rule): ends (REVOKED) the running memberships that {@code accountId} paid for in this provider
     * when the account is no longer an owner of it. Called after a manager leaves or is removed and after a role
     * change (ownership handed over).
     */
    void revokeIfPayerLostOwnership(UUID accountId, UUID providerId);

    /** Q58 for account deletion: ends every running membership the account paid for. Call before the account row is deleted. */
    void revokeAllPaidBy(UUID accountId);
}
