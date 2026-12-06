package com.kursbul.api.dto.image;

import java.util.UUID;

/**
 * One picture as the clients see it (doc 25): its id (for the delete and order routes), the pixel size of the large file and the
 * three public addresses. The addresses are on the public image address (R2_PUBLIC_BASE_URL); a storage key or the bucket's own
 * address is never part of an answer. Sizes: a photo 320 / 800 / 1600 px wide, a logo 128 / 256 / 512 (never enlarged).
 */
public record ImageResponse(UUID id, int width, int height, Urls urls) {

    /** {@code small}, {@code medium} and {@code large} are the three files of the picture. */
    public record Urls(String small, String medium, String large) {
    }
}
