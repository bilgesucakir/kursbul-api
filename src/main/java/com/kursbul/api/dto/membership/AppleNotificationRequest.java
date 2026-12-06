package com.kursbul.api.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The body of App Store Server Notifications V2: one signed JWS. */
public record AppleNotificationRequest(@NotBlank @Size(max = 60000) String signedPayload) {
}
