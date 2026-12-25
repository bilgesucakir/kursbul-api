package com.kursbul.api.client;

import java.util.Optional;

/** Asks Google Play about subscription purchases (docs/27-api-membership.md). Tests replace it, so no test calls Google. */
public interface GooglePlayClient {

    /** False when the service account key is missing or unreadable. */
    boolean isConfigured();

    /** The purchase as Google knows it now; empty when Google does not know the token. */
    Optional<PlaySubscription> find(String purchaseToken);

    /** Tells Google the purchase was delivered. Google refunds a purchase that is not acknowledged within 3 days. Repeating it is fine. */
    void acknowledge(String productId, String purchaseToken);

    /** Google did not answer (or refused our key): nothing is known about the purchase, try again later. */
    class GooglePlayUnavailableException extends RuntimeException {
        public GooglePlayUnavailableException(String message) {
            super(message);
        }
    }
}
