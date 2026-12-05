package com.kursbul.api.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body of Apple's server-to-server notification: a signed JWT. */
public record AppleNotificationRequest(@NotBlank @Size(max = 16384) String payload) {

    @Override
    public String toString() {
        return "AppleNotificationRequest[hidden]";
    }
}
