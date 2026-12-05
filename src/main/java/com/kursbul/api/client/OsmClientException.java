package com.kursbul.api.client;

/**
 * An OpenStreetMap call failed (network, timeout, bad status, unreadable answer, or the clients are switched off). The message
 * is ours and never holds upstream text, URLs or the query, so it is safe to log.
 */
public class OsmClientException extends RuntimeException {

    public OsmClientException(String message) {
        super(message);
    }

    public OsmClientException(String message, Throwable cause) {
        super(message, cause);
    }
}
