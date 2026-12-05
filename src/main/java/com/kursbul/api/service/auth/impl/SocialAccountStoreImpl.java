package com.kursbul.api.service.auth.impl;

import static com.kursbul.api.util.auth.AuthSupport.inUse;

import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.service.auth.SocialAccountStore;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The database steps of Google / Apple sign-in and linking, each in one short transaction (no network inside). */
@Service
public class SocialAccountStoreImpl implements SocialAccountStore {

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final SessionService sessions;
    private final Clock clock;

    public SocialAccountStoreImpl(AccountRepository accounts, AuthIdentityRepository identities, SessionService sessions, Clock clock) {
        this.sessions = sessions;
        this.accounts = accounts;
        this.identities = identities;
        this.clock = clock;
    }

    /**
     * Sign-in decision (login flow, doc 13). Throws 403 ACCOUNT_DISABLED, 409 ACCOUNT_EXISTS_UNVERIFIED (the email
     * belongs to an account that never verified it: linking would let whoever registered it first keep access) or
     * 400 SOCIAL_EMAIL_MISSING (Apple gave no email and there is no identity to go by).
     */
    @Override
    @Transactional(readOnly = true)
    public Lookup lookup(SocialIdentity id) {
        Optional<AuthIdentityEntity> existing = identities.findByMethodAndSubject(id.method(), id.subject());
        if (existing.isPresent()) {
            AccountEntity account = existing.get().getAccount();
            requireActive(account);
            return new Lookup(Kind.EXISTING_IDENTITY, account.getId(), existing.get().getId());
        }
        if (id.email() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOCIAL_EMAIL_MISSING",
                    "The provider did not share an email address. Remove this app from your Apple ID settings and sign in again.");
        }
        Optional<AccountEntity> byEmail = accounts.findByEmail(id.email());
        if (byEmail.isEmpty()) {
            return new Lookup(Kind.NEW_ACCOUNT, null, null);
        }
        AccountEntity account = byEmail.get();
        requireActive(account);
        if (account.getEmailVerifiedAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS_UNVERIFIED",
                    "An account with this email exists but its email is not verified. Log in with your password and verify it first, then link this sign-in method.");
        }
        return new Lookup(Kind.LINKABLE_ACCOUNT, account.getId(), null);
    }

    /** Marks a sign-in on an existing identity: last_used_at, a changed provider email, a new Apple refresh token. */
    @Override
    @Transactional
    public void touch(UUID identityId, SocialIdentity id, String refreshTokenEnc) {
        identities.findById(identityId).ifPresent(identity -> {
            identity.setLastUsedAt(clock.instant());
            if (id.email() != null && !id.email().equalsIgnoreCase(identity.getProviderEmail())) {
                identity.setProviderEmail(id.email());
            }
            if (refreshTokenEnc != null) {
                identity.setProviderRefreshTokenEnc(refreshTokenEnc);
            }
        });
    }

    /**
     * Links a verified provider identity to an account. Idempotent when the identity already belongs to this account.
     * 409 IDENTITY_IN_USE when it belongs to another account; 409 METHOD_ALREADY_LINKED when this account already has a
     * different identity of the same provider.
     */
    @Override
    @Transactional
    public AuthIdentityEntity link(UUID accountId, SocialIdentity id, String refreshTokenEnc) {
        Optional<AuthIdentityEntity> existing = identities.findByMethodAndSubject(id.method(), id.subject());
        if (existing.isPresent()) {
            AuthIdentityEntity identity = existing.get();
            if (!identity.getAccount().getId().equals(accountId)) {
                throw inUse();
            }
            identity.setLastUsedAt(clock.instant());
            if (refreshTokenEnc != null) {
                identity.setProviderRefreshTokenEnc(refreshTokenEnc);
            }
            return identity;
        }
        if (identities.existsByAccount_IdAndMethod(accountId, id.method())) {
            throw new ApiException(HttpStatus.CONFLICT, "METHOD_ALREADY_LINKED", "This account already has a sign-in of this kind.");
        }
        AuthIdentityEntity identity = new AuthIdentityEntity();
        identity.setAccount(accounts.getReferenceById(accountId));
        identity.setMethod(id.method());
        identity.setSubject(id.subject());
        identity.setProviderEmail(id.email());
        identity.setProviderRefreshTokenEnc(refreshTokenEnc);
        identity.setLastUsedAt(clock.instant());
        try {
            return identities.saveAndFlush(identity);
        } catch (DataIntegrityViolationException e) {
            throw inUse();
        }
    }

    /**
     * Apple says the person revoked consent or deleted their Apple account: remove that identity and end every session
     * of the account. The account itself stays (doc 13). Unknown subjects are ignored (idempotent).
     */
    @Override
    @Transactional
    public void removeAppleIdentityAndSessions(String subject) {
        identities.findByMethodAndSubject(AuthMethod.APPLE, subject).ifPresent(identity -> {
            UUID accountId = identity.getAccount().getId();
            identities.delete(identity);
            identities.flush();
            sessions.revokeAll(accountId);
        });
    }

    private static void requireActive(AccountEntity account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled.");
        }
    }
}
