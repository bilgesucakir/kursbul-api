package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.chat.enums.ChatSide;
import java.time.Instant;
import java.util.UUID;

/**
 * One message. {@code side} is who wrote it; {@code own} is true when it came from the viewer's side (for a manager:
 * from the provider, whoever of the managers wrote it). {@code senderName} is the display name of the sending side: the
 * provider's name for provider messages (never the manager's name), and, in the provider's view, the account holder's
 * name for user messages (null in the user's own view).
 */
public record MessageResponse(UUID id, ChatSide side, boolean own, String senderName, String body, UUID courseId, Instant createdAt) {
}
