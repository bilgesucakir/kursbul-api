package com.kursbul.api.client;

import java.util.Optional;

/**
 * The two Apple calls we make: exchange an authorization code for a refresh token, and revoke a refresh token
 * (App Store rule for account deletion). Behind an interface so tests use a fake and never reach Apple.
 * Failures throw a RuntimeException; callers log and carry on.
 */
public interface AppleAuthClient {

    /** False when the Apple key settings are empty: callers then skip both calls. */
    boolean isConfigured();

    /** @return the refresh token, or empty when Apple did not return one */
    Optional<String> exchangeCode(String clientId, String authorizationCode);

    void revokeRefreshToken(String clientId, String refreshToken);
}
