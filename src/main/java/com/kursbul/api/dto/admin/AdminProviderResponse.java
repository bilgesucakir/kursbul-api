package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.entity.provider.enums.ProviderType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A provider for the admin: the switch, whether the public sees it, and its managers with their names (no emails or phones). */
public record AdminProviderResponse(UUID id, String name, ProviderType providerType, boolean active, boolean publiclyVisible, String planCode,
                                    List<Member> members, Instant createdAt, Instant updatedAt) {

    public record Member(UUID accountId, String firstName, String lastName, ProviderMemberRole role, AccountStatus accountStatus, Instant joinedAt) {
    }
}
