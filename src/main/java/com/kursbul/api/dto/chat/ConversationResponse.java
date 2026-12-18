package com.kursbul.api.dto.chat;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.chat.enums.ChatSide;
import java.time.Instant;
import java.util.UUID;

/**
 * A thread as the user sees it (doc 21). {@code lastMessage} is the newest TEXT message; {@code lastEvent} is set when the newest item is a step line. {@code unreadCount} = messages of the provider the account has not read.
 * {@code blockedByMe}: the user blocked the provider. {@code canSend} is false while either side has blocked (who did
 * is not said). The provider's managers are never named: replies come from {@code providerName}. {@code providerLogo} is the provider's logo (null when it has none).
 */
public record ConversationResponse(
        UUID id,
        UUID providerId,
        String providerName,
        ImageResponse providerLogo,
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
