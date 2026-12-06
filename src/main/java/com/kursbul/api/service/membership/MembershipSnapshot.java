package com.kursbul.api.service.membership;

import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import java.time.Instant;
import java.util.UUID;

/**
 * The membership of one provider at one moment. {@code planCode} is the plan of the running membership or
 * {@code FREE_PERIOD}; null when the state is NONE. The payer id is internal and never leaves the service layer.
 */
public record MembershipSnapshot(MembershipState state, String planCode, Instant freePeriodEndsAt, Instant expiresAt,
                                 MembershipSource source, Boolean autoRenew, UUID payerId) {

    /** FREE_PERIOD, ACTIVE or GRACE: the provider may publish and its courses are public. */
    public boolean hasAccess() {
        return state != MembershipState.NONE;
    }
}
