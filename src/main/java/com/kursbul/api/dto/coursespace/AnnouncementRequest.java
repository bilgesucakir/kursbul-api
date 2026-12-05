package com.kursbul.api.dto.coursespace;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Create or fully replace an announcement. {@code pinned} missing means false. */
public record AnnouncementRequest(
        @NotBlank @Size(max = 150) String title,
        @NotBlank @Size(max = 5000) String body,
        Boolean pinned) {
}
