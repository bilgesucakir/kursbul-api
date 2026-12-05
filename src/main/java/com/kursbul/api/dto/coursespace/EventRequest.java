package com.kursbul.api.dto.coursespace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Create or fully replace an event. {@code linkUrl} is checked like the provider's links (absolute http or https, up to 300 characters). */
public record EventRequest(
        @NotBlank @Size(max = 150) String title,
        @NotNull Instant startsAt,
        Instant endsAt,
        @Size(max = 200) String place,
        @Size(max = 2000) String description,
        String linkUrl) {
}
