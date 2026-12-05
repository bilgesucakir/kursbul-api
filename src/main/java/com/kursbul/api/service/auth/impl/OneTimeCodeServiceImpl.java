package com.kursbul.api.service.auth.impl;

import static com.kursbul.api.util.auth.AuthSupport.invalid;

import com.kursbul.api.entity.account.OneTimeCodeEntity;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.OneTimeCodeRepository;
import com.kursbul.api.service.auth.OneTimeCodeService;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.auth.AuthSupport;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * One-time codes for email verification, password reset and account deletion.
 * 6 digits, HMAC-SHA256(pepper) stored, 15 minutes, single use, 5 wrong tries kill the code, 60 seconds between
 * two codes of the same purpose. Issuing a new code kills the older unused codes of the same purpose.
 */
@Service
public class OneTimeCodeServiceImpl implements OneTimeCodeService {

    public static final Duration TTL = Duration.ofMinutes(15);
    public static final Duration RESEND_COOLDOWN = Duration.ofSeconds(60);
    public static final int MAX_FAILED_ATTEMPTS = 5;

    private static final SecureRandom RANDOM = new SecureRandom();

    private final OneTimeCodeRepository codes;
    private final AccountRepository accounts;
    private final TokenHasher hasher;
    private final Clock clock;

    public OneTimeCodeServiceImpl(OneTimeCodeRepository codes, AccountRepository accounts, TokenHasher hasher, Clock clock) {
        this.codes = codes;
        this.accounts = accounts;
        this.hasher = hasher;
        this.clock = clock;
    }

    /** Creates a code and returns it in plain text (to be emailed). Throws 429 CODE_COOLDOWN when asked again within 60 seconds. */
    @Override
    @Transactional
    public String issue(UUID accountId, OneTimeCodePurpose purpose) {
        return issueIfAllowed(accountId, purpose).orElseThrow(() -> new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                "CODE_COOLDOWN", "A code was sent a moment ago. Wait a minute before asking for a new one.", RESEND_COOLDOWN.toSeconds()));
    }

    /** Like {@link #issue}, for a code that belongs to an address (EMAIL_CHANGE_NEW): the address is stored with the code. */
    @Override
    @Transactional
    public String issue(UUID accountId, OneTimeCodePurpose purpose, String newEmail) {
        return issueIfAllowed(accountId, purpose, newEmail).orElseThrow(() -> new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                "CODE_COOLDOWN", "A code was sent a moment ago. Wait a minute before asking for a new one.", RESEND_COOLDOWN.toSeconds()));
    }

    /** Like {@link #issue} but returns empty during the cooldown (for flows that must answer the same either way). */
    @Override
    @Transactional
    public Optional<String> issueIfAllowed(UUID accountId, OneTimeCodePurpose purpose) {
        return issueIfAllowed(accountId, purpose, null);
    }

    @Override
    @Transactional
    public Optional<String> issueIfAllowed(UUID accountId, OneTimeCodePurpose purpose, String newEmail) {
        Instant now = clock.instant();
        Optional<OneTimeCodeEntity> latest = codes.findFirstByAccount_IdAndPurposeOrderByCreatedAtDesc(accountId, purpose);
        if (latest.isPresent() && latest.get().getCreatedAt().plus(RESEND_COOLDOWN).isAfter(now)) {
            return Optional.empty();
        }
        codes.killUnused(accountId, purpose, now);
        String code = String.format("%06d", RANDOM.nextInt(1_000_000));
        OneTimeCodeEntity entity = new OneTimeCodeEntity();
        entity.setAccount(accounts.getReferenceById(accountId));
        entity.setPurpose(purpose);
        entity.setCodeHash(hash(accountId, purpose, code));
        entity.setExpiresAt(now.plus(TTL));
        entity.setNewEmail(newEmail);
        codes.save(entity);
        return Optional.of(code);
    }

    /**
     * Checks a code WITHOUT using it. A wrong code counts as a failed attempt (5 kill the code). All failures give
     * the same error, so a caller cannot tell "wrong", "expired", "used" or "no code" apart.
     * Must run inside a transaction that does not roll back on {@link ApiException}, so the failed attempt is saved.
     * Call {@link #consume} when the protected action is done.
     */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public OneTimeCodeEntity check(UUID accountId, OneTimeCodePurpose purpose, String code) {
        OneTimeCodeEntity entity = codes.findFirstByAccount_IdAndPurposeAndUsedAtIsNullOrderByCreatedAtDesc(accountId, purpose)
                .orElseThrow(AuthSupport::invalid);
        if (!entity.getExpiresAt().isAfter(clock.instant()) || entity.getFailedAttempts() >= MAX_FAILED_ATTEMPTS) {
            throw invalid();
        }
        if (!TokenHasher.equal(hash(accountId, purpose, code), entity.getCodeHash())) {
            entity.setFailedAttempts(entity.getFailedAttempts() + 1);
            throw invalid();
        }
        return entity;
    }

    /** Marks a checked code as used (and forgets the address stored with it). */
    @Override
    public void consume(OneTimeCodeEntity entity) {
        entity.setUsedAt(clock.instant());
        entity.setNewEmail(null);
    }

    /**
     * {@link #check} and {@link #consume} in one transaction of its own, for callers that are not transactional themselves.
     * A wrong code still counts as a failed attempt (the transaction commits although the exception is thrown).
     */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public void verifyAndConsume(UUID accountId, OneTimeCodePurpose purpose, String code) {
        consume(check(accountId, purpose, code));
    }

    private String hash(UUID accountId, OneTimeCodePurpose purpose, String code) {
        // Bound to the account and the purpose, so a code can never be replayed for another account or purpose.
        return hasher.hash("code:" + purpose.name(), accountId + ":" + code);
    }
}
