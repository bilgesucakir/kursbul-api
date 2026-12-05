package com.kursbul.api.dto.chat;

import java.time.Instant;
import java.util.UUID;

/**
 * A provider the account blocked in chat (doc 21). Shown by name only, like everywhere on the user side. To unblock, use
 * {@code POST /accounts/{accountId}/conversations/{conversationId}/unblock} with {@code conversationId}: there is one thread per provider.
 */
public record BlockedProviderResponse(UUID providerId, String providerName, UUID conversationId, Instant blockedAt) {
}
