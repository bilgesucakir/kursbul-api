package com.kursbul.api.service.image.support;

import com.kursbul.api.client.ImageStorage;
import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.image.ImageEntity;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.repository.image.ImageRepository;
import com.kursbul.api.util.image.ImageFormat;
import com.kursbul.api.util.image.ImageProcessor;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Builds {@link ImageResponse}s: the public addresses come from the image storage ({@link ImageStorage#publicUrl}), so every
 * answer, in every output, goes through this one place. The raw reads for the provider, course and venue answers (a bounded
 * number of queries, never one per row) are here too.
 */
@Component
public class ImageViews {

    private final ImageStorage storage;
    private final ImageRepository images;

    public ImageViews(ImageStorage storage, ImageRepository images) {
        this.storage = storage;
        this.images = images;
    }

    /** The file name of a variant: {@code <baseKey>/<nominal width>.jpg|png}. */
    public static String variantKey(String baseKey, int nominalWidth, ImageFormat format) {
        return baseKey + "/" + nominalWidth + "." + format.extension();
    }

    /** Nominal widths of a kind: small, medium, large. */
    public static int[] widths(ImageKind kind) {
        return kind == ImageKind.PROVIDER_LOGO ? ImageProcessor.LOGO_WIDTHS : ImageProcessor.PHOTO_WIDTHS;
    }

    public ImageResponse response(UUID id, ImageKind kind, int width, int height, String baseKey, String contentType) {
        ImageFormat format = ImageFormat.ofContentType(contentType);
        int[] w = widths(kind);
        return new ImageResponse(id, width, height, new ImageResponse.Urls(
                storage.publicUrl(variantKey(baseKey, w[0], format)),
                storage.publicUrl(variantKey(baseKey, w[1], format)),
                storage.publicUrl(variantKey(baseKey, w[2], format))));
    }

    public ImageResponse response(ImageEntity e) {
        return response(e.getId(), e.getKind(), e.getWidth(), e.getHeight(), e.getBaseKey(), e.getContentType());
    }

    /** The small file of a course photo (photos are always JPEG), for the cards. Null without a photo. */
    public String thumbnailUrl(String baseKey) {
        return baseKey == null ? null : storage.publicUrl(variantKey(baseKey, ImageProcessor.PHOTO_WIDTHS[0], ImageFormat.JPEG));
    }

    // ---------------------------------------------------------------- reads

    /** The logo of a provider (not in the map when there is none). One query. */
    public Map<ImageKind, ImageResponse> providerImages(UUID providerId) {
        Map<ImageKind, ImageResponse> out = new EnumMap<>(ImageKind.class);
        for (ImageEntity e : images.findByProvider_IdAndKindIn(providerId, List.of(ImageKind.PROVIDER_LOGO))) {
            out.put(e.getKind(), response(e));
        }
        return out;
    }

    /** The logos of several providers by provider id (a provider without a logo is not in the map). One query. */
    public Map<UUID, ImageResponse> providerLogos(Collection<UUID> providerIds) {
        Map<UUID, ImageResponse> out = new HashMap<>();
        if (providerIds.isEmpty()) {
            return out;
        }
        for (ImageEntity e : images.findLogosOfProviders(providerIds)) {
            out.put(e.getProvider().getId(), response(e));
        }
        return out;
    }

    /** The photos of one course in their order. */
    public List<ImageResponse> coursePhotos(UUID courseId) {
        return images.findCoursePhotos(courseId).stream().map(this::response).toList();
    }

    /** The photos of several venues in their order, by venue id. One query. */
    public Map<UUID, List<ImageResponse>> locationPhotos(Collection<UUID> locationIds) {
        Map<UUID, List<ImageResponse>> out = new HashMap<>();
        if (locationIds.isEmpty()) {
            return out;
        }
        for (ImageEntity e : images.findLocationPhotos(locationIds)) {
            out.computeIfAbsent(e.getLocation().getId(), k -> new java.util.ArrayList<>()).add(response(e));
        }
        return out;
    }

}
