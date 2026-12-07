package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.TwoFactorConfirmResponse;
import com.kursbul.api.dto.auth.TwoFactorEnrolmentResponse;
import com.kursbul.api.dto.auth.TwoFactorStatusResponse;
import java.util.UUID;

/**
 * Enrolment of an admin's two-factor sign-in (TOTP, RFC 6238; docs 13 and 23). The secret is made on the server, stored encrypted
 * (FieldEncryptor) and shown once. 2FA is on after the first code is confirmed; then ten one-time recovery codes are shown once and only
 * their HMAC hashes are kept. Turning it off is SQL by the database owner, there is no API route.
 */
public interface AdminTwoFactorService {

    TwoFactorStatusResponse status(UUID accountId);

    /** Makes (or replaces, while not confirmed) the secret. 409 {@code TWO_FACTOR_ALREADY_ENABLED} once confirmed. Logged. */
    TwoFactorEnrolmentResponse startEnrolment(UUID accountId);

    /** Checks the first code, switches 2FA on and returns the recovery codes. 400 {@code INVALID_TWO_FACTOR_CODE}, 409 {@code TWO_FACTOR_NOT_STARTED}. Logged. */
    TwoFactorConfirmResponse confirm(UUID accountId, String code);

    /** True when the account has confirmed two-factor. */
    boolean isEnabled(UUID accountId);
}
