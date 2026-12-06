package com.kursbul.api.client;

/** The signed data from the App Store is not valid: bad format, bad chain, bad signature. The message never holds the data. */
public class InvalidSignedDataException extends RuntimeException {

    public InvalidSignedDataException(String message) {
        super(message, null, false, false);
    }

    public InvalidSignedDataException(String message, Throwable cause) {
        super(message, cause, false, false);
    }
}
