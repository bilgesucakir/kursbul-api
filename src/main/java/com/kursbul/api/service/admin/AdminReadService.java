package com.kursbul.api.service.admin;

import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminActivityEntry;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.common.PageResponse;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The admin read views (doc 11 "the admin sees everything", doc 23): the whole activity log, an account (found by exact email
 * or id) and a provider. Single views of an account or a provider are recorded in the activity log ("admin viewed ..."). Reading
 * the activity log itself is not (it would log its own reads without end).
 */
public interface AdminReadService {

    PageResponse<AdminActivityEntry> activity(UUID providerId, UUID actorAccountId, UUID subjectAccountId, String targetType, UUID targetId, String action, ActorKind actorKind, LocalDate from, LocalDate to, int page, int size);

    /** Exact email only (no listing, no partial match). Logged, found or not; the email itself is never written to the log. */
    AdminAccountResponse lookupByEmail(String rawEmail);

    AdminAccountResponse account(UUID accountId);

    /** Not scoped to the provider's own history (providerId null), so the team does not see the admin's reading. */
    AdminProviderResponse provider(UUID providerId);
}
