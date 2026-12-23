package com.kursbul.api.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Push notifications through Firebase Cloud Messaging ({@code kursbul.push.*}, docs/35-api-push.md).
 *
 * @param firebaseServiceAccountJson the full JSON key of the Firebase service account (env {@code FIREBASE_SERVICE_ACCOUNT_JSON}).
 *                                   Empty: nothing is sent, the in-app notifications work as before.
 * @param async                      send on a background thread after the commit (default). Tests set it off to send right after
 *                                   the commit on the request thread.
 * @param maxDevicesPerAccount       phones one account may register; the least recently seen goes when one more registers.
 */
@ConfigurationProperties("kursbul.push")
public record PushProperties(@DefaultValue("") String firebaseServiceAccountJson,
                             @DefaultValue("true") boolean async,
                             @DefaultValue("10") int maxDevicesPerAccount) {

    public boolean configured() {
        return firebaseServiceAccountJson != null && !firebaseServiceAccountJson.isBlank();
    }
}
