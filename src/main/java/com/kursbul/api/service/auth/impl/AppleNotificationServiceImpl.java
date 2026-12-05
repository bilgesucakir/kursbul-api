package com.kursbul.api.service.auth.impl;

import com.kursbul.api.client.AppleTokenVerifier;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.auth.AppleNotificationService;
import com.kursbul.api.service.auth.SocialAccountStore;
import com.nimbusds.jose.util.JSONObjectUtils;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Apple server-to-server notifications (doc 13). A valid payload always gets 200 (idempotent); an invalid one 400.
 * {@code consent-revoked} and {@code account-delete}: the APPLE identity is deleted and all sessions of the account end.
 * The account itself is NOT deleted. {@code email-enabled} / {@code email-disabled}: nothing to do (no personal data kept).
 */
@Service
public class AppleNotificationServiceImpl implements AppleNotificationService {

    private final AppleTokenVerifier verifier;
    private final SocialAccountStore store;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;

    public AppleNotificationServiceImpl(AppleTokenVerifier verifier, SocialAccountStore store, RateLimiter rateLimiter, RateLimitProperties limits) {
        this.verifier = verifier;
        this.store = store;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
    }

    @Override
    public void handle(String payload, String ip) {
        rateLimiter.check("social-notify-ip", ip, limits.refreshPerIp(), limits.refreshWindow());
        Jwt jwt;
        try {
            jwt = verifier.verifyNotification(payload);
        } catch (ApiException e) {
            if (e.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
                throw e;
            }
            throw invalid();
        }
        Map<String, Object> events = events(jwt.getClaim("events"));
        Object type = events.get("type");
        Object sub = events.get("sub");
        if (!(type instanceof String t) || !(sub instanceof String s) || s.isBlank() || s.length() > 255) {
            throw invalid();
        }
        switch (t) {
            case "consent-revoked", "account-delete" -> store.removeAppleIdentityAndSessions(s);
            default -> {
                // email-enabled / email-disabled and unknown types: nothing to do.
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> events(Object claim) {
        try {
            if (claim instanceof Map<?, ?> m) {
                return (Map<String, Object>) m;
            }
            if (claim instanceof String s) {
                return JSONObjectUtils.parse(s);
            }
        } catch (Exception e) {
            // falls through
        }
        throw invalid();
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_NOTIFICATION", "The notification is not valid.");
    }
}
