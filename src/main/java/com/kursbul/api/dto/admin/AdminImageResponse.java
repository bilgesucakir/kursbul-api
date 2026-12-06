package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.image.enums.ImageKind;
import java.util.UUID;

/** The answer of removing a picture: which one it was. The row is gone and its files are queued for deletion (doc 25). */
public record AdminImageResponse(UUID id, ImageKind kind, UUID providerId) {
}
