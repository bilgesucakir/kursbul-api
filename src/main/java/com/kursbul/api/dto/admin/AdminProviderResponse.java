package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.entity.provider.enums.ProviderType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A provider for the admin: the switch, whether the public sees it, its membership state (docs/27; no payer) and its managers with their names (no emails or phones). */
public record AdminProviderResponse(UUID id, String name, ProviderType providerType, boolean active, boolean publiclyVisible, String planCode,
                                    List<Member> members, Membership membership, Instant createdAt, Instant updatedAt) {

    /** The membership as of now. The payer is not shown. Admins cannot grant or switch plans (doc 09 Q57). */
    public record Membership(MembershipState state, String planCode, Instant freePeriodEndsAt, Instant expiresAt, MembershipSource source, Boolean autoRenew) {
    }

    public record Member(UUID accountId, String firstName, String lastName, ProviderMemberRole role, AccountStatus accountStatus, Instant joinedAt) {
    }
}
