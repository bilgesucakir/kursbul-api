package com.kursbul.api.service.membership;

import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import java.time.Instant;
import java.util.UUID;

/**
 * The membership of one provider at one moment. {@code planCode} is the plan of the running membership (STARTER or PRO); null when
 * the state is NONE. {@code freeTrial} says the running period is the plan's free month (the store's free trial, no payment yet); it
 * ends at {@code expiresAt}. The payer id is internal and never leaves the service layer.
 */
public record MembershipSnapshot(MembershipState state, String planCode, boolean freeTrial, Instant expiresAt,
                                 MembershipSource source, Boolean autoRenew, UUID payerId) {

    /** ACTIVE or GRACE: the provider may publish and its courses are public. */
    public boolean hasAccess() {
        return state != MembershipState.NONE;
    }
}
