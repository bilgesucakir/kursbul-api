package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.EmailChangeRequest;
import java.util.UUID;

/**
 * Changing the account's email address (doc 13, "Change email"), in two steps.
 * <ol>
 *   <li>{@link #request}: re-authenticate (the password, or for an account without one the EMAIL_CHANGE_OLD code sent to the
 *       current address by {@link #sendCurrentEmailCode}), then a 6-digit EMAIL_CHANGE_NEW code is mailed to the NEW address.
 *       <b>Same answer whether the new address is free or not</b> (no account enumeration): for a taken address the code row is
 *       made exactly the same way (so the one-minute cooldown, the failed-attempt count and the answer are identical), but the
 *       mail is not sent, so nobody can ever know the code and the confirm can only fail with the generic invalid-code error.</li>
 *   <li>{@link #confirm}: the code checks out, the address is still free, the email is changed and verified, the password
 *       identity's subject follows, every other session is revoked, and the OLD address gets a notice with the new address masked.</li>
 * </ol>
 * Linked Google / Apple identities are looked up by their provider subject, not by email, so they stay linked and keep working
 * even when their provider email differs from the new address.
 * <p>{@link #request} is deliberately not transactional: each step is its own short transaction, so a 429 or a wrong code
 * can never turn a later commit into an {@code UnexpectedRollbackException}.
 */
public interface EmailChangeService {

    /** Sends the EMAIL_CHANGE_OLD code to the CURRENT address. Only for accounts without a password (409 PASSWORD_REAUTH_REQUIRED otherwise). */
    void sendCurrentEmailCode(UUID accountId, String ip);

    /** Step 1. Answers (202) the same for a free and a taken address. */
    void request(UUID accountId, EmailChangeRequest request, String ip);

    /** Step 2. Every failure (wrong, expired, used, none, address taken meanwhile) gives the same INVALID_OR_EXPIRED_CODE. */
    void confirm(UUID accountId, String code, String ip);
}
