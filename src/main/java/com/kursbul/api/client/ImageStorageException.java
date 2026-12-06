package com.kursbul.api.client;

/** The image storage could not do what was asked. The message is fixed text: no keys, no provider answer. */
public class ImageStorageException extends RuntimeException {

    public ImageStorageException(String message) {
        super(message, null, false, false);
    }
}
