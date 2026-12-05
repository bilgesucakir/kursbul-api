package com.kursbul.api.dto.account;

import java.time.Instant;
import java.util.UUID;

/**
 * One signed-in device or browser (a refresh token family), as its owner sees it. {@code id} is the session id for
 * {@code DELETE .../sessions/{sessionId}}; it is not a token. {@code deviceLabel} is whatever coarse label the client
 * sent at login ("iOS app", "Web"), or null. No address, no IP and no user agent are stored.
 * {@code lastUsedAt} is the last login or token refresh; {@code current} marks the session of the access token that asked.
 */
public record SessionResponse(UUID id, Instant createdAt, Instant lastUsedAt, String deviceLabel, boolean current) {
}
