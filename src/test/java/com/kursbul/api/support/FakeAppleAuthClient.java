package com.kursbul.api.support;

import com.kursbul.api.client.AppleAuthClient;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Test double for the two Apple calls: no network. Records revocations, can be told to fail. */
public class FakeAppleAuthClient implements AppleAuthClient {

    /** authorization code -> refresh token returned by the "exchange". */
    public final Map<String, String> refreshTokenByCode = new ConcurrentHashMap<>();
    /** "clientId|refreshToken" of every revoke call. */
    public final List<String> revoked = new CopyOnWriteArrayList<>();
    /** "clientId|redirectUri" (redirectUri may be null) of every exchange call. */
    public final List<String> exchanges = new CopyOnWriteArrayList<>();
    public volatile boolean failExchange;
    public volatile boolean failRevoke;

    public void reset() {
        refreshTokenByCode.clear();
        revoked.clear();
        exchanges.clear();
        failExchange = false;
        failRevoke = false;
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public Optional<String> exchangeCode(String clientId, String authorizationCode, String redirectUri) {
        exchanges.add(clientId + "|" + redirectUri);
        if (failExchange) {
            throw new IllegalStateException("apple is down");
        }
        return Optional.ofNullable(refreshTokenByCode.get(authorizationCode));
    }

    @Override
    public void revokeRefreshToken(String clientId, String refreshToken) {
        if (failRevoke) {
            throw new IllegalStateException("apple is down");
        }
        revoked.add(clientId + "|" + refreshToken);
    }
}
