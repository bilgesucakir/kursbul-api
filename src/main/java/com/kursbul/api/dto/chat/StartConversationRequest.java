package com.kursbul.api.dto.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** A user starts (or continues) the thread with a provider. {@code courseId} is the course page it was started from (optional). */
public record StartConversationRequest(
        @NotNull UUID providerId,
        UUID courseId,
        @NotBlank @Size(max = 2000) String body) {
}
