package com.kursbul.api.service.auth;


/**
 * Apple server-to-server notifications (doc 13). A valid payload always gets 200 (idempotent); an invalid one 400.
 * {@code consent-revoked} and {@code account-delete}: the APPLE identity is deleted and all sessions of the account end.
 * The account itself is NOT deleted. {@code email-enabled} / {@code email-disabled}: nothing to do (no personal data kept).
 */
public interface AppleNotificationService {

    void handle(String payload, String ip);
}
