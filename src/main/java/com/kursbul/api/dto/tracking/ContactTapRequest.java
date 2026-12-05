package com.kursbul.api.dto.tracking;

import jakarta.validation.constraints.NotNull;

/** Body of the contact-tap beacon. */
public record ContactTapRequest(@NotNull ContactKind kind) {
}
