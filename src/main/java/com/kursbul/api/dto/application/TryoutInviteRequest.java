package com.kursbul.api.dto.application;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/** Invite to the tryout (sports courses with tryouts only). Date and place are required; "what to bring" goes in the notes. */
public record TryoutInviteRequest(
        Integer version,
        @NotNull Instant tryoutAt,
        @NotBlank @Size(max = 200) String tryoutPlace,
        @Size(max = 500) String tryoutNotes) {
}
