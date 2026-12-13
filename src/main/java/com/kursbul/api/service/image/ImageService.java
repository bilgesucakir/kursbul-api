package com.kursbul.api.service.image;

import com.kursbul.api.dto.image.ImageOrderRequest;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.image.enums.ImageKind;
import java.util.List;
import java.util.UUID;
import org.springframework.web.multipart.MultipartFile;

/**
 * Uploading, replacing, deleting and ordering pictures (doc 25): the provider's logo, the photos of a course and the
 * photos of a venue. Pictures only come through the API (never straight to the bucket): the bytes are checked, re-encoded
 * without any metadata and written to the image storage, then the row is saved. The caller's right to be here is the same
 * as for editing the parent (provider: owner or admin; course: any member or admin; venue: owner or admin).
 */
public interface ImageService {

    /** Puts the logo ({@code PROVIDER_LOGO}, the only provider picture since the cover photo was removed 2026-12-13); a picture that is already there is replaced (its files are queued for deletion). */
    ImageResponse setProviderImage(UUID providerId, ImageKind kind, MultipartFile file);

    /** Removes the logo. 404 IMAGE_NOT_FOUND when there is none. */
    void deleteProviderImage(UUID providerId, ImageKind kind);

    /** Adds a photo at the end of the course's photos. 409 PHOTO_LIMIT at 8. */
    ImageResponse addCoursePhoto(UUID providerId, UUID courseId, MultipartFile file);

    void deleteCoursePhoto(UUID providerId, UUID courseId, UUID imageId);

    /** The photo ids in the new order: every photo of the course exactly once, else 400 INVALID_IMAGE_ORDER. */
    List<ImageResponse> reorderCoursePhotos(UUID providerId, UUID courseId, ImageOrderRequest request);

    /** Adds a photo at the end of the venue's photos. 409 PHOTO_LIMIT at 8. */
    ImageResponse addLocationPhoto(UUID providerId, UUID locationId, MultipartFile file);

    void deleteLocationPhoto(UUID providerId, UUID locationId, UUID imageId);

    List<ImageResponse> reorderLocationPhotos(UUID providerId, UUID locationId, ImageOrderRequest request);
}
