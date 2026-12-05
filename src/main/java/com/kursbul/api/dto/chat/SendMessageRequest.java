package com.kursbul.api.dto.chat;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** A message. {@code courseId} (optional) tags it with a public course of the provider and becomes the thread's course. */
public record SendMessageRequest(
        @NotBlank @Size(max = 2000) String body,
        UUID courseId) {
}
