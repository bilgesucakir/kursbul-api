package com.kursbul.api.service.account;

import java.util.UUID;

/** Email verification and the DELETE_ACCOUNT code mail. */
public interface EmailVerificationService {

    void confirm(UUID accountId, String code, String ip);

    /** Sends a new verification code. 429 CODE_COOLDOWN when the last one was sent less than a minute ago. */
    void resend(UUID accountId, String ip);

    /** Sends a DELETE_ACCOUNT code. Only for accounts without a password (the others confirm with their password). */
    void sendDeletionCode(UUID accountId, boolean hasPassword, String ip);
}
