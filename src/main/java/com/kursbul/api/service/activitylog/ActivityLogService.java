package com.kursbul.api.service.activitylog;

import com.kursbul.api.entity.activitylog.enums.ActorRole;
import java.util.Map;
import java.util.UUID;

/**
 * Writes the append-only activity log (doc 11, doc 12 section 14). Always joins the caller's transaction
 * ({@code MANDATORY}), so an entry exists exactly when its change was committed.
 * <p>{@code details} must never hold personal values (names, emails, phones, health data, tokens): field names, ids
 * and enum values only. Reusable by every later step.
 */
public interface ActivityLogService {

    /**
     * @param actorAccountId   who did it (null = system)
     * @param providerId       the provider whose log this belongs to (null = no provider scope)
     * @param subjectAccountId the account the entry is about, so it is deleted with that account (null = none)
     */
    void record(UUID actorAccountId, ActorRole actorRole, UUID providerId, UUID subjectAccountId, String action, String targetType, UUID targetId, Map<String, Object> details);
}
