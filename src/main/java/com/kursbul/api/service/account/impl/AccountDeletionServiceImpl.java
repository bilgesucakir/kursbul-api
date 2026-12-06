package com.kursbul.api.service.account.impl;

import com.kursbul.api.client.SocialVerifiers;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.account.DeleteAccountRequest;
import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.listener.account.AccountDeletionListener;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.activitylog.ActivityLogRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.account.AccountDeletionService;
import com.kursbul.api.service.auth.OneTimeCodeService;
import com.kursbul.api.service.auth.PasswordService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Deletes an account for real (doc 07): the account row (the database cascades to identities, tokens, codes, consents,
 * applications, reviews...) and the activity log entries, which have no foreign key and are deleted explicitly.
 * <p>Needs re-authentication: the current password, or for accounts without a password a DELETE_ACCOUNT email code
 * or a fresh Google ID token / Apple identity token (+ rawNonce) of this account (issued in the last 5 minutes). An account that is the only OWNER of a provider cannot be deleted
 * until ownership is handed over (409 SOLE_PROVIDER_OWNER).
 */
@Service
public class AccountDeletionServiceImpl implements AccountDeletionService {

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final ProviderMemberRepository members;
    private final ActivityLogRepository activityLog;
    private final OneTimeCodeService codes;
    private final PasswordService passwords;
    private final ObjectProvider<AccountDeletionListener> listeners;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final SocialVerifiers verifiers;
    private final Clock clock;

    public AccountDeletionServiceImpl(AccountRepository accounts, AuthIdentityRepository identities, ProviderMemberRepository members,
                                      ActivityLogRepository activityLog, OneTimeCodeService codes, PasswordService passwords,
                                      ObjectProvider<AccountDeletionListener> listeners, RateLimiter rateLimiter, RateLimitProperties limits,
                                      SocialVerifiers verifiers, Clock clock) {
        this.verifiers = verifiers;
        this.clock = clock;
        this.accounts = accounts;
        this.identities = identities;
        this.members = members;
        this.activityLog = activityLog;
        this.codes = codes;
        this.passwords = passwords;
        this.listeners = listeners;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
    }

    @Override
    public boolean hasPassword(UUID accountId) {
        return identities.existsByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD);
    }

    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public void delete(UUID accountId, DeleteAccountRequest request, String ip) {
        rateLimiter.check("code-ip", ip, limits.codeAttemptPerIp(), limits.codeAttemptWindow());
        rateLimiter.check("code-account", accountId.toString(), limits.codeAttemptPerAccount(), limits.codeAttemptWindow());
        accounts.findById(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));

        reauthenticate(accountId, request);
        remove(accountId);
    }

    /** The admin's deletion (doc 23): the same steps without re-authentication. The caller checks that it is an admin. */
    @Override
    @Transactional
    public void deleteWithoutReauthentication(UUID accountId) {
        accounts.findById(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "Account not found."));
        remove(accountId);
    }

    private void remove(UUID accountId) {
        if (!members.findProviderIdsWhereSoleOwner(accountId, ProviderMemberRole.OWNER).isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "SOLE_PROVIDER_OWNER",
                    "You are the only owner of a provider. Hand over the ownership before deleting your account.");
        }

        listeners.orderedStream().forEach(l -> l.beforeAccountDeleted(accountId));
        activityLog.deleteAllForAccount(accountId);
        accounts.deleteById(accountId);
        accounts.flush();
    }

    private static final Duration MAX_TOKEN_AGE = Duration.ofMinutes(5);

    /** A Google / Apple token proves it is the person: valid token, an identity of THIS account, issued in the last 5 minutes. */
    private void reauthenticateWithProvider(UUID accountId, AuthMethod method, String token, String rawNonce) {
        SocialIdentity id;
        try {
            id = verifiers.get(method).verify(token, rawNonce);
        } catch (ApiException e) {
            if (e.getStatus() == HttpStatus.SERVICE_UNAVAILABLE) {
                throw e;
            }
            throw reauthFailed();
        }
        Instant now = clock.instant();
        boolean fresh = id.issuedAt() != null && id.issuedAt().isAfter(now.minus(MAX_TOKEN_AGE));
        boolean mine = identities.findByMethodAndSubject(method, id.subject())
                .filter(i -> i.getAccount().getId().equals(accountId)).isPresent();
        if (!fresh || !mine) {
            throw reauthFailed();
        }
    }

    private static ApiException reauthFailed() {
        return new ApiException(HttpStatus.FORBIDDEN, "REAUTHENTICATION_FAILED", "Sign in again with Google or Apple to delete the account.");
    }

    /** A code is not marked as used: it is deleted together with the account, in the same transaction. */
    private void reauthenticate(UUID accountId, DeleteAccountRequest request) {
        if (request != null && request.googleIdToken() != null && !request.googleIdToken().isBlank()) {
            reauthenticateWithProvider(accountId, AuthMethod.GOOGLE, request.googleIdToken(), null);
            return;
        }
        if (request != null && request.appleIdentityToken() != null && !request.appleIdentityToken().isBlank()) {
            reauthenticateWithProvider(accountId, AuthMethod.APPLE, request.appleIdentityToken(), request.rawNonce());
            return;
        }
        Optional<AuthIdentityEntity> password = identities.findByAccount_IdAndMethod(accountId, AuthMethod.EMAIL_PASSWORD);
        if (password.isPresent()) {
            if (request == null || request.password() == null || request.password().isEmpty()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED", "Send your current password to delete the account.");
            }
            if (!passwords.verify(request.password(), password.get().getPasswordHash())) {
                throw new ApiException(HttpStatus.FORBIDDEN, "REAUTHENTICATION_FAILED", "The password is incorrect.");
            }
            return;
        }
        if (request == null || request.code() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REAUTHENTICATION_REQUIRED", "Send the code from the deletion email.");
        }
        codes.check(accountId, OneTimeCodePurpose.DELETE_ACCOUNT, request.code());
    }
}
