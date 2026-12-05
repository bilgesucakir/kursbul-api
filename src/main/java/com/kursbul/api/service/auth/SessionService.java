package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.AuthResponse;
import java.util.UUID;

/**
 * Sessions = refresh token families. Any sign-in method calls {@link #startSession} to get the token pair for an
 * account (password login now, Google / Apple in part 2).
 * <ul>
 *   <li>Refresh token: 32 random bytes, Base64url, 30 days. Only HMAC-SHA256(pepper) is stored.</li>
 *   <li>Rotation: every refresh marks the old token used and issues a new one in the same family.</li>
 *   <li>Reuse detection: presenting a used or revoked token revokes the whole family.</li>
 * </ul>
 */
public interface SessionService {

    /** Starts a new session (a new token family) for an account that has just proved who it is. */
    AuthResponse startSession(UUID accountId, String deviceLabel);

    /** Exchanges a refresh token for a new pair. The old token can never be used again. */
    AuthResponse rotate(String rawRefreshToken, String deviceLabel);

    /** Logout: revokes the family of this refresh token, if it belongs to the account. Unknown tokens are ignored. */
    void logout(UUID accountId, String rawRefreshToken);

    /**
     * Ends every session of the account: revokes all refresh tokens and bumps the token version, so every
     * access token already issued stops working at once. Used by "log out everywhere", password change / reset.
     */
    void revokeAll(UUID accountId);
}
