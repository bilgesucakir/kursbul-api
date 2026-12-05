package com.kursbul.api.dto.chat;

import com.kursbul.api.entity.chat.enums.ChatSide;
import java.time.Instant;

/** The newest message of a thread in a list: a preview of the first 100 characters. */
public record LastMessageResponse(String preview, ChatSide side, Instant createdAt) {
}
