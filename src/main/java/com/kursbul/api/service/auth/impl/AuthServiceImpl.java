package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.dto.auth.LoginRequest;
import com.kursbul.api.dto.auth.RefreshRequest;
import com.kursbul.api.dto.auth.RegisterRequest;
import com.kursbul.api.dto.auth.SignInResult;
import com.kursbul.api.dto.auth.TwoFactorVerifyRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mail.CodeEmail;
import com.kursbul.api.mail.EmailSender;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.auth.AccountRegistrar;
import com.kursbul.api.service.auth.AuthService;
import com.kursbul.api.service.auth.OneTimeCodeService;
import com.kursbul.api.service.auth.PasswordService;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.service.auth.TwoFactorSignInService;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import com.kursbul.api.util.auth.AgePolicy;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Sign-up, login, refresh and logout with email and password.
 * <p>This class is not transactional on purpose: password hashing (slow, memory hungry) must not hold a database
 * connection. Each database step runs in its own short transaction in the collaborating services.
 */
@Service
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final AccountRegistrar registrar;
    private final PasswordService passwords;
    private final SessionService sessions;
    private final OneTimeCodeService codes;
    private final EmailSender emailSender;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;
    private final LegalService legal;
    private final TwoFactorSignInService twoFactorSignIn;

    public AuthServiceImpl(AccountRepository accounts, AuthIdentityRepository identities, AccountRegistrar registrar,
                           PasswordService passwords, SessionService sessions, OneTimeCodeService codes, EmailSender emailSender,
                           RateLimiter rateLimiter, RateLimitProperties limits, Clock clock, LegalService legal,
                           TwoFactorSignInService twoFactorSignIn) {
        this.twoFactorSignIn = twoFactorSignIn;
        this.accounts = accounts;
        this.identities = identities;
        this.registrar = registrar;
        this.passwords = passwords;
        this.sessions = sessions;
        this.codes = codes;
        this.emailSender = emailSender;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
        this.legal = legal;
    }

    /**
     * Sign-up. The answer is the same whether the email is new or already registered (no account enumeration):
     * the controller returns 202 "check your email" in both cases. For an existing email nothing is sent and
     * nothing is changed; the password is still hashed so the response time is similar.
     */
    @Override
    public void register(RegisterRequest request, String ip) {
        rateLimiter.check("register-ip", ip, limits.registerPerIp(), limits.registerWindow());
        legal.requireCurrent(LegalText.TERMS, request.acceptedTermsVersion());
        legal.requireCurrent(LegalText.PRIVACY, request.acceptedPrivacyVersion());
        AgePolicy.requireAdult(request.birthDate(), clock);
        passwords.checkPolicy(request.password());
        String hash = passwords.hash(request.password());

        if (accounts.existsByEmail(request.email())) {
            return;
        }
        UUID accountId;
        try {
            accountId = registrar.create(request, hash);
        } catch (DataIntegrityViolationException e) {
            // A parallel sign-up with the same email won the race. Same answer as for any existing email.
            return;
        }
        sendCode(accountId, request.email(), OneTimeCodePurpose.VERIFY_EMAIL);
    }

    /** Same error and similar timing for an unknown email and a wrong password. */
    @Override
    public SignInResult login(LoginRequest request, String ip) {
        rateLimiter.check("login-ip", ip, limits.loginPerIp(), limits.loginWindow());
        rateLimiter.check("login-account", request.email(), limits.loginPerAccount(), limits.loginWindow());

        Optional<AccountEntity> account = accounts.findByEmail(request.email());
        Optional<AuthIdentityEntity> identity = account.flatMap(a -> identities.findByAccount_IdAndMethod(a.getId(), AuthMethod.EMAIL_PASSWORD));
        // No identity (unknown email, or a Google-only account): verify() still does the full Argon2 work.
        boolean ok = passwords.verify(request.password(), identity.map(AuthIdentityEntity::getPasswordHash).orElse(null));
        if (!ok || account.isEmpty()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Email or password is incorrect.");
        }
        if (account.get().getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "This account is disabled.");
        }
        // An admin with two-factor on gets a challenge instead of tokens (docs 13, 23); everyone else a session.
        return twoFactorSignIn.finish(account.get().getId(), request.deviceLabel());
    }

    @Override
    public AuthResponse verifyTwoFactor(TwoFactorVerifyRequest request, String ip) {
        return twoFactorSignIn.verify(request, ip);
    }

    @Override
    public AuthResponse refresh(RefreshRequest request, String ip) {
        rateLimiter.check("refresh-ip", ip, limits.refreshPerIp(), limits.refreshWindow());
        return sessions.rotate(request.refreshToken(), request.deviceLabel());
    }

    @Override
    public void logout(UUID accountId, String refreshToken) {
        sessions.logout(accountId, refreshToken);
    }

    /** Emails a code. A mail failure is logged (type only, no address) and does not fail the request: the user can ask for a new code. */
    void sendCode(UUID accountId, String email, OneTimeCodePurpose purpose) {
        try {
            codes.issueIfAllowed(accountId, purpose)
                    .ifPresent(code -> emailSender.sendCode(new CodeEmail(accountId, email, purpose, code, null)));
        } catch (RuntimeException e) {
            log.warn("Could not send {} code for account {}: {}", purpose, accountId, e.getClass().getSimpleName());
        }
    }

}
