package com.kursbul.api.dto.notification;

import com.kursbul.api.entity.common.enums.NotificationType;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** One row of the in-app inbox. {@code payload} holds ids for deep links (course, announcement, event, application ...), nothing personal. */
public record NotificationResponse(UUID id, NotificationType type, Map<String, Object> payload, boolean read, Instant readAt, Instant createdAt) {
}
