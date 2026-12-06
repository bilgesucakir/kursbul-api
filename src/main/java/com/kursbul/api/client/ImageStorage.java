package com.kursbul.api.client;

/**
 * Where the picture files live (docs/25-api-images.md). Implementations: {@link R2ImageStorage} (Cloudflare R2, the real
 * one), {@link LocalImageStorage} (a folder, local profile only), {@link NotConfiguredImageStorage} (prod without R2 settings)
 * and an in-memory one in the tests. Keys are random ({@code img/<uuid>/<size>.jpg}); callers never build a key from a name or an id.
 * Failures are {@link ImageStorageException} without any detail of the provider's answer.
 */
public interface ImageStorage {

    /** False when no storage is set up: uploads answer 503 IMAGES_NOT_CONFIGURED and nothing is written. */
    boolean isAvailable();

    /**
     * Writes one file. Files are immutable (a new upload gets a new key), so they are served with
     * {@code Cache-Control: public, max-age=31536000, immutable}.
     */
    void put(String key, byte[] bytes, String contentType);

    /** Deletes every file whose key starts with the prefix. Nothing to delete is not an error (the job may run twice). */
    void deleteByPrefix(String prefix);

    /** The address the public reads the file at: the public base URL, a slash and the key. */
    String publicUrl(String key);
}
