package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.PasswordResetConfirmRequest;

/** Forgot password: request a code by email, confirm it with a new password. Revokes every session. */
public interface PasswordResetService {

    /**
     * Always completes normally, so the controller answers 202 the same way for known and unknown emails.
     * A code is sent only for an existing account that has a password, and not more often than once a minute.
     */
    void request(String email, String ip);

    /** Sets the new password, uses the code, and ends all sessions. Unknown email and wrong code give the same error. */
    void confirm(PasswordResetConfirmRequest request, String ip);
}
