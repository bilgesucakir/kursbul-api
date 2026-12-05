package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An account as {@link AccountResponse} (with its status) plus the providers it manages. Never a hash, token or code. */
public record AdminAccountResponse(AccountResponse account, List<Membership> memberships) {

    public record Membership(UUID providerId, String providerName, ProviderMemberRole role, Instant joinedAt) {
    }
}
