package com.kursbul.api.dto.membership;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** A Cloud Pub/Sub push: {@code data} is the base64 of Google Play's Real-time developer notification. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoogleNotificationRequest(@NotNull @Valid Message message) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(@NotBlank @Size(max = 20000) String data, @NotBlank @Size(max = 64) String messageId) {
    }
}
