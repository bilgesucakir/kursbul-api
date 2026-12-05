package com.kursbul.api.dto.chat;

import java.util.List;

/** Messages oldest first. {@code hasMore}: there are more in the direction that was asked (older for the default and {@code before}, newer for {@code after}). */
public record MessageListResponse(List<MessageResponse> items, boolean hasMore) {
}
