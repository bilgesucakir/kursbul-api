package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.SessionResponse;
import java.util.List;
import java.util.UUID;

/**
 * The signed-in devices of an account (doc 13, "Active sessions"). A session is a refresh token family: it is active while its
 * newest token is neither used, revoked nor expired. Ownership is checked by the controller (@access); a session id of another
 * account answers the same 404 as a missing or already ended one.
 */
public interface AccountSessionService {

    /** Active sessions, the most recently used first. {@code currentSessionId} (from the access token) may be null. */
    List<SessionResponse> list(UUID accountId, UUID currentSessionId);

    /** Ends one session: its refresh tokens are revoked (its access token stops working at most 15 minutes later). */
    void revoke(UUID accountId, UUID sessionId);
}
