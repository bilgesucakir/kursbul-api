package com.kursbul.api.dto.image;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** The photos of a course or venue in their new order: every photo id exactly once (doc 25). */
public record ImageOrderRequest(@NotNull @Size(max = 8) List<@NotNull UUID> imageIds) {
}
