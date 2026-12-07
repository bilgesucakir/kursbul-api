package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.image.enums.ImageKind;
import java.time.Instant;
import java.util.UUID;

/** A row of the admin picture list (admin panel 3.7): the three public addresses so the admin can look, and where the picture belongs. */
public record AdminImageItem(UUID id, ImageKind kind, UUID providerId, String providerName, UUID courseId, UUID locationId, ImageResponse image,
                             boolean publiclyVisible, Instant createdAt) {
}
