package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.chat.enums.ChatSide;
import com.kursbul.api.entity.chat.enums.MessageKind;
import java.time.Instant;
import java.util.UUID;

/**
 * One item of a thread. {@code kind} is TEXT (a written message) or APPLICATION_EVENT (a quiet step line, {@code event} is set,
 * {@code body} and {@code senderName} are null). {@code side} is who wrote it, or for a step line the side that caused the step;
 * {@code own} is true when it came from the viewer's side (for a manager: from the provider, whoever of the managers wrote it).
 * {@code senderName} is the display name of the sending side: the provider's name for provider messages (never the manager's name),
 * and, in the provider's view, the account holder's name for user messages (null in the user's own view).
 */
public record MessageResponse(UUID id, MessageKind kind, ChatSide side, boolean own, String senderName, String body, UUID courseId, Instant createdAt,
                              MessageEventResponse event) {
}
