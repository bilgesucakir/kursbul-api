package com.kursbul.api.service.account.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.account.EmailChangeRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.OneTimeCodeEntity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mail.CodeEmail;
import com.kursbul.api.mail.EmailChangedEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.mail.EmailTemplates;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.account.RefreshTokenRepository;
import com.kursbul.api.security.AccountPrincipal;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.account.EmailChangeService;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.auth.OneTimeCodeService;
import com.kursbul.api.service.auth.PasswordService;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
@Service
public class EmailChangeServiceImpl implements EmailChangeService {

    private static final Logger log = LoggerFactory.getLogger(EmailChangeServiceImpl.class);

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final RefreshTokenRepository refreshTokens;
    private final OneTimeCodeService codes;
    private final PasswordService passwords;
    private final EmailSender emailSender;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final ActivityLogService activity;
    private final Clock clock;

    public EmailChangeServiceImpl(AccountRepository accounts, AuthIdentityRepository identities, RefreshTokenRepository refreshTokens,
                                  OneTimeCodeService codes, PasswordService passwords, EmailSender emailSender, RateLimiter rateLimiter,
                                  RateLimitProperties limits, ActivityLogService activity, Clock clock) {
        this.accounts = accounts;
        this.identities = identities;
        this.refreshTokens = refreshTokens;
        this.codes = codes;
        this.passwords = passwords;
        this.emailSender = emailSender;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.activity = activity;
        this.clock = clock;
    }

    /** Sends the EMAIL_CHANGE_OLD code to the CURRENT address. Only for accounts without a password (409 PASSWORD_REAUTH_REQUIRED otherwise). */
    @Override
    public void sendCurrentEmailCode(UUID accountId, String ip) {
        if (identities.existsByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD)) {
            throw new ApiException(HttpStatus.CONFLICT, "PASSWORD_REAUTH_REQUIRED", "This account confirms an email change with its password.");
        }
        limitRequests(accountId, ip);
        AccountEntity account = load(accountId);
        String code = codes.issue(accountId, OneTimeCodePurpose.EMAIL_CHANGE_OLD);
        emailSender.sendCode(new CodeEmail(accountId, account.getEmail(), OneTimeCodePurpose.EMAIL_CHANGE_OLD, code, account.getLanguage()));
    }

    /** Step 1. Answers (202) the same for a free and a taken address. */
    @Override
    public void request(UUID accountId, EmailChangeRequest request, String ip) {
        limitRequests(accountId, ip);
        limitCodeAttempts(accountId, ip); // wrong passwords and wrong codes count here
        AccountEntity account = load(accountId);
        reauthenticate(accountId, request);

        String newEmail = request.newEmail();
        // Always made, always the same: see the class comment.
        String code = codes.issue(accountId, OneTimeCodePurpose.EMAIL_CHANGE_NEW, newEmail);
        if (!accounts.existsByEmail(newEmail)) { // also true for the current address of this account
            try {
                emailSender.sendCode(new CodeEmail(accountId, newEmail, OneTimeCodePurpose.EMAIL_CHANGE_NEW, code, account.getLanguage()));
            } catch (RuntimeException e) {
                // The same answer either way; the person asks again after the cooldown. No address in the log.
                log.warn("Could not send the email change code for account {}: {}", accountId, e.getClass().getSimpleName());
            }
        }
    }

    /** Step 2. Every failure (wrong, expired, used, none, address taken meanwhile) gives the same INVALID_OR_EXPIRED_CODE. */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public void confirm(UUID accountId, String code, String ip) {
        limitCodeAttempts(accountId, ip);
        AccountEntity account = load(accountId);
        OneTimeCodeEntity entity = codes.check(accountId, OneTimeCodePurpose.EMAIL_CHANGE_NEW, code);
        String newEmail = entity.getNewEmail();
        boolean taken = newEmail == null || accounts.existsByEmail(newEmail);
        codes.consume(entity); // a code is used up either way (the failure below is committed: noRollbackFor)
        if (taken) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OR_EXPIRED_CODE", "The code is wrong or has expired.");
        }

        Instant now = clock.instant();
        String oldEmail = account.getEmail();
        account.setEmail(newEmail);
        account.setEmailVerifiedAt(now); // the code was delivered to the new address
        // The password identity's subject is the login email (unique with the method): it follows, or the old address could never sign up again.
        identities.findByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD).ifPresent(i -> i.setSubject(newEmail));
        accounts.saveAndFlush(account);

        // Every other session ends. The current refresh token family survives, but the token version moves on, so every access
        // token (also this request's) stops working: the client's next call answers 401 and it refreshes as usual.
        AccountPrincipal caller = Caller.current();
        if (caller.sessionId() != null) {
            refreshTokens.revokeAllExceptFamily(accountId, caller.sessionId(), now);
        } else {
            refreshTokens.revokeAllForAccount(accountId, now);
        }
        accounts.bumpTokenVersion(accountId);
        activity.record(accountId, Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId,
                ActivityActions.ACCOUNT_EMAIL_CHANGED, ActivityActions.TARGET_ACCOUNT, accountId, null);

        EmailChangedEmail notice = new EmailChangedEmail(accountId, oldEmail, EmailTemplates.maskEmail(newEmail), account.getLanguage());
        afterCommit(() -> {
            try {
                emailSender.sendEmailChanged(notice);
            } catch (RuntimeException e) {
                log.warn("Could not send the email changed notice for account {}: {}", accountId, e.getClass().getSimpleName());
            }
        });
    }

    // ---------------------------------------------------------------- helpers

    private void reauthenticate(UUID accountId, EmailChangeRequest request) {
        Optional<AuthIdentityEntity> password = identities.findByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD);
        if (password.isPresent()) {
            if (request.currentPassword() == null || request.currentPassword().isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED", "Send your current password to change the email address.");
            }
            if (!passwords.verify(request.currentPassword(), password.get().getPasswordHash())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "REAUTHENTICATION_FAILED", "The password is incorrect.");
            }
            return;
        }
        if (request.code() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED", "Send the code from the email sent to your current address.");
        }
        codes.verifyAndConsume(accountId, OneTimeCodePurpose.EMAIL_CHANGE_OLD, request.code());
    }

    private AccountEntity load(UUID accountId) {
        return accounts.findById(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
    }

    private void limitRequests(UUID accountId, String ip) {
        rateLimiter.check("email-change-ip", ip, limits.resendPerIp(), limits.resendWindow());
        rateLimiter.check("email-change-account", accountId.toString(), limits.resendPerAccount(), limits.resendWindow());
    }

    private void limitCodeAttempts(UUID accountId, String ip) {
        rateLimiter.check("code-ip", ip, limits.codeAttemptPerIp(), limits.codeAttemptWindow());
        rateLimiter.check("code-account", accountId.toString(), limits.codeAttemptPerAccount(), limits.codeAttemptWindow());
    }

    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }
}
