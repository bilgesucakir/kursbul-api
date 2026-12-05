package com.kursbul.api.service.auth.impl;

import com.kursbul.api.dto.auth.RegisterRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.ConsentRecordEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.account.enums.ConsentType;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.repository.account.ConsentRecordRepository;
import com.kursbul.api.service.auth.AccountRegistrar;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates the account, its password identity and the two consent records in one transaction. */
@Service
public class AccountRegistrarImpl implements AccountRegistrar {

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final ConsentRecordRepository consents;
    private final Clock clock;

    public AccountRegistrarImpl(AccountRepository accounts, AuthIdentityRepository identities, ConsentRecordRepository consents, Clock clock) {
        this.accounts = accounts;
        this.identities = identities;
        this.consents = consents;
        this.clock = clock;
    }

    /** @return the new account id. A duplicate email fails with a DataIntegrityViolationException. */
    @Override
    @Transactional
    public UUID create(RegisterRequest request, String passwordHash) {
        AccountEntity account = new AccountEntity();
        // The type comes from a two-value enum (USER / PROVIDER_MANAGER); ADMIN cannot be requested.
        account.setAccountType(AccountType.valueOf(request.accountType().name()));
        account.setEmail(request.email());
        account.setFirstName(request.firstName());
        account.setLastName(request.lastName());
        account.setBirthDate(request.birthDate());
        account.setStatus(AccountStatus.ACTIVE);
        account.setTokenVersion(0);
        account = accounts.saveAndFlush(account);

        AuthIdentityEntity identity = new AuthIdentityEntity();
        identity.setAccount(account);
        identity.setMethod(AuthMethod.EMAIL_PASSWORD);
        identity.setSubject(request.email());
        identity.setPasswordHash(passwordHash);
        identities.save(identity);

        Instant now = clock.instant();
        consents.save(consent(account, ConsentType.TERMS, request.acceptedTermsVersion(), now));
        consents.save(consent(account, ConsentType.PRIVACY_NOTICE, request.acceptedPrivacyVersion(), now));
        return account.getId();
    }

    /** @return the new account id. A duplicate email or identity fails with a DataIntegrityViolationException. */
    @Override
    @Transactional
    public UUID createSocial(SocialRegistration r) {
        Instant now = clock.instant();
        AccountEntity account = new AccountEntity();
        account.setAccountType(AccountType.valueOf(r.accountType().name()));
        account.setEmail(r.email());
        account.setEmailVerifiedAt(now);
        account.setFirstName(r.firstName());
        account.setLastName(r.lastName());
        account.setBirthDate(r.birthDate());
        account.setStatus(AccountStatus.ACTIVE);
        account.setTokenVersion(0);
        account = accounts.saveAndFlush(account);

        AuthIdentityEntity identity = new AuthIdentityEntity();
        identity.setAccount(account);
        identity.setMethod(r.method());
        identity.setSubject(r.subject());
        identity.setProviderEmail(r.email());
        identity.setProviderRefreshTokenEnc(r.refreshTokenEnc());
        identity.setLastUsedAt(now);
        identities.saveAndFlush(identity);

        consents.save(consent(account, ConsentType.TERMS, r.termsVersion(), now));
        consents.save(consent(account, ConsentType.PRIVACY_NOTICE, r.privacyVersion(), now));
        return account.getId();
    }

    private static ConsentRecordEntity consent(AccountEntity account, ConsentType type, String version, Instant now) {
        ConsentRecordEntity c = new ConsentRecordEntity();
        c.setAccount(account);
        c.setConsentType(type);
        c.setTextVersion(version);
        c.setGivenAt(now);
        return c;
    }
}
