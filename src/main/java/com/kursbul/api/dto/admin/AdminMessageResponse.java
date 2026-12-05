package com.kursbul.api.dto.admin;

import java.util.UUID;

/** The answer of removing a message: the row stays, its body is the fixed marker. */
public record AdminMessageResponse(UUID id, UUID conversationId, String body) {
}
