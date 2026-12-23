package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the admin membership list (admin panel 3.8), one per provider, with the same rules as the provider's own membership (doc 27).
 * {@code planCode} is STARTER or PRO (null when the state is NONE); {@code freeTrial} says the running period is the plan's free month.
 * The payer is never shown.
 */
public record AdminMembershipItem(UUID providerId, String providerName, MembershipState state, String planCode, boolean freeTrial, MembershipSource source,
                                  Instant expiresAt, Boolean autoRenew) {
}
