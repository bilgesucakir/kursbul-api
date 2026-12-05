package com.kursbul.api.service.auth;

import com.kursbul.api.entity.account.OneTimeCodeEntity;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.exception.ApiException;
import java.util.Optional;
import java.util.UUID;

/**
 * One-time codes for email verification, password reset and account deletion.
 * 6 digits, HMAC-SHA256(pepper) stored, 15 minutes, single use, 5 wrong tries kill the code, 60 seconds between
 * two codes of the same purpose. Issuing a new code kills the older unused codes of the same purpose.
 */
public interface OneTimeCodeService {

    /** Creates a code and returns it in plain text (to be emailed). Throws 429 CODE_COOLDOWN when asked again within 60 seconds. */
    String issue(UUID accountId, OneTimeCodePurpose purpose);

    /** Like {@link #issue}, for a code that belongs to an address (EMAIL_CHANGE_NEW): the address is stored with the code. */
    String issue(UUID accountId, OneTimeCodePurpose purpose, String newEmail);

    /** Like {@link #issue} but returns empty during the cooldown (for flows that must answer the same either way). */
    Optional<String> issueIfAllowed(UUID accountId, OneTimeCodePurpose purpose);

    Optional<String> issueIfAllowed(UUID accountId, OneTimeCodePurpose purpose, String newEmail);

    /**
     * Checks a code WITHOUT using it. A wrong code counts as a failed attempt (5 kill the code). All failures give
     * the same error, so a caller cannot tell "wrong", "expired", "used" or "no code" apart.
     * Must run inside a transaction that does not roll back on {@link ApiException}, so the failed attempt is saved.
     * Call {@link #consume} when the protected action is done.
     */
    OneTimeCodeEntity check(UUID accountId, OneTimeCodePurpose purpose, String code);

    /** Marks a checked code as used (and forgets the address stored with it). */
    void consume(OneTimeCodeEntity entity);

    /**
     * {@link #check} and {@link #consume} in one transaction of its own, for callers that are not transactional themselves.
     * A wrong code still counts as a failed attempt (the transaction commits although the exception is thrown).
     */
    void verifyAndConsume(UUID accountId, OneTimeCodePurpose purpose, String code);
}
