package com.kursbul.api.dto.activitylog;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * One entry of a provider's history (doc 11, doc 22). The internal row id, the account ids and the account the entry is
 * about are never shown. {@code details} holds names of fields, enum values and ids only (the writers never store personal values).
 */
public record ActivityEntryResponse(Instant occurredAt, Actor actor, String action, String targetType, UUID targetId, Map<String, Object> details) {

    /**
     * Who did it. {@code kind}: MANAGER (a member of this provider; {@code role} OWNER or STAFF and {@code name}), USER
     * (a family member or student: no name, no id), ADMIN (the platform), SYSTEM. {@code name} is null when the manager's account no longer exists.
     */
    public record Actor(ActorKind kind, String role, String name) {
    }
}
