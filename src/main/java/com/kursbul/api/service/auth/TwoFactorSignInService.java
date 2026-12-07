package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.dto.auth.SignInResult;
import com.kursbul.api.dto.auth.TwoFactorVerifyRequest;
import java.util.UUID;

/**
 * The second factor of an admin sign-in (docs 13 and 23). Every first-factor method (password, Google, Apple) ends in {@link #finish}:
 * an account of type ADMIN with two-factor on gets a short-lived challenge instead of tokens, and {@link #verify} turns the challenge and a
 * code into the normal token response.
 */
public interface TwoFactorSignInService {

    /** A session for everyone, except an ADMIN with two-factor on: a challenge (no tokens, no session started, no login logged yet). */
    SignInResult finish(UUID accountId, String deviceLabel);

    /**
     * Challenge token plus a 6-digit code (or a recovery code) gives the session. Rate limited like login (per IP and per account). Every
     * failure (bad or expired challenge, wrong code, a code already used, a disabled account) is the same 401 {@code INVALID_TWO_FACTOR_CODE}.
     */
    AuthResponse verify(TwoFactorVerifyRequest request, String ip);
}
