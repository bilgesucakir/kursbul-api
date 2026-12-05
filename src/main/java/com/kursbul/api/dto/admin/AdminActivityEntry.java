package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.activitylog.enums.ActorRole;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** One entry of the whole activity log, as stored (doc 11: the admin sees everything). {@code details} never holds personal values. */
public record AdminActivityEntry(long id, Instant occurredAt, UUID actorAccountId, ActorRole actorRole, UUID providerId, UUID subjectAccountId,
                                 String action, String targetType, UUID targetId, Map<String, Object> details) {
}
