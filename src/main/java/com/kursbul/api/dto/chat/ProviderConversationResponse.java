package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.chat.enums.ChatSide;
import java.time.Instant;
import java.util.UUID;

/**
 * A thread as the provider's managers see it (doc 21). {@code lastMessage} is the newest TEXT message; {@code lastEvent} is set when the newest item is a step line. The user is shown by the first and last name of the account
 * holder and nothing else: never the email, phone or account id. {@code unreadCount} is one number for the whole provider
 * (one shared read mark per thread, V26: the same for every manager). {@code blockedByMe}: this provider blocked the user.
 */
public record ProviderConversationResponse(
        UUID id,
        String userFirstName,
        String userLastName,
        UUID courseId,
        String courseName,
        ChatSide startedBy,
        Instant lastMessageAt,
        LastMessageResponse lastMessage,
        LastEventResponse lastEvent,
        long unreadCount,
        boolean blockedByMe,
        boolean canSend,
        Instant createdAt) {
}
