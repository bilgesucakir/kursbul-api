package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An account as {@link AccountResponse} (with its status), the providers it manages and plain counts of what it did (admin panel 3.3: no
 * contents). Never a hash, token or code.
 */
public record AdminAccountResponse(AccountResponse account, List<Membership> memberships, Counts counts) {

    public record Membership(UUID providerId, String providerName, ProviderMemberRole role, Instant joinedAt) {
    }

    /** {@code conversations} are the threads the person started or joined as a user; {@code reportsMade} the reports they filed. */
    public record Counts(long applications, long savedCourses, long conversations, long reportsMade) {
    }
}
