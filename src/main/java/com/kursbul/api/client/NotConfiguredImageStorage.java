package com.kursbul.api.client;

/** Used when no storage is set up (prod without the R2 settings): the app starts, uploads answer 503 IMAGES_NOT_CONFIGURED. */
public class NotConfiguredImageStorage implements ImageStorage {

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public void put(String key, byte[] bytes, String contentType) {
        throw new ImageStorageException("The image storage is not configured.");
    }

    @Override
    public void deleteByPrefix(String prefix) {
        throw new ImageStorageException("The image storage is not configured.");
    }

    @Override
    public String publicUrl(String key) {
        return "/" + key; // never reached for a real answer: no image can exist without a storage
    }
}
