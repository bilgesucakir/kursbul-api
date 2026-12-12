package com.kursbul.api.service.auth.impl;

import com.kursbul.api.client.SocialVerifiers;
import com.kursbul.api.config.AppleAndroidProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.auth.AppleHandoffRequest;
import com.kursbul.api.dto.auth.AppleSignInRequest;
import com.kursbul.api.dto.auth.GoogleSignInRequest;
import com.kursbul.api.dto.auth.SocialCompleteRequest;
import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.dto.auth.SocialSignInResponse;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.auth.AccountRegistrar;
import com.kursbul.api.service.auth.AppleTokenService;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.service.auth.TwoFactorSignInService;
import com.kursbul.api.service.auth.SignupTokenService;
import com.kursbul.api.service.auth.SocialAccountStore;
import com.kursbul.api.service.auth.SocialAccountStore.Lookup;
import com.kursbul.api.service.auth.SocialAuthService;
import com.kursbul.api.service.auth.support.AppleHandoffStore;
import com.kursbul.api.service.legal.LegalService;
import com.kursbul.api.service.legal.LegalText;
import com.kursbul.api.util.auth.AgePolicy;
import com.kursbul.api.util.auth.AuthSupport;
import java.time.Clock;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Sign in with Google / Apple (doc 13). Not transactional on purpose: token verification and the Apple call are
 * network work; the database steps run in {@link SocialAccountStore} and {@link AccountRegistrar}.
 * <ol>
 *   <li>identity (method, subject) exists: account must be ACTIVE, then a session;</li>
 *   <li>no identity, the provider email matches a VERIFIED account: link, then a session (an unverified account: 409);</li>
 *   <li>otherwise SIGNUP_REQUIRED with a signup token; {@link #complete} creates the account.</li>
 * </ol>
 */
@Service
public class SocialAuthServiceImpl implements SocialAuthService {

    private final SocialVerifiers verifiers;
    private final SocialAccountStore store;
    private final SignupTokenService signupTokens;
    private final AppleTokenService apple;
    private final SessionService sessions;
    private final TwoFactorSignInService twoFactorSignIn;
    private final AccountRegistrar registrar;
    private final AccountRepository accounts;
    private final AuthIdentityRepository identities;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;
    private final LegalService legal;
    private final AppleHandoffStore handoffs;
    private final AppleAndroidProperties androidApple;

    public SocialAuthServiceImpl(SocialVerifiers verifiers, SocialAccountStore store, SignupTokenService signupTokens,
                                 AppleTokenService apple, SessionService sessions, AccountRegistrar registrar,
                                 AccountRepository accounts, AuthIdentityRepository identities, RateLimiter rateLimiter,
                                 RateLimitProperties limits, Clock clock, LegalService legal,
                                 TwoFactorSignInService twoFactorSignIn,
                                 AppleHandoffStore handoffs, AppleAndroidProperties androidApple) {
        this.handoffs = handoffs;
        this.androidApple = androidApple;
        this.twoFactorSignIn = twoFactorSignIn;
        this.verifiers = verifiers;
        this.store = store;
        this.signupTokens = signupTokens;
        this.apple = apple;
        this.sessions = sessions;
        this.registrar = registrar;
        this.accounts = accounts;
        this.identities = identities;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
        this.legal = legal;
    }

    @Override
    public SocialSignInResponse signInWithGoogle(GoogleSignInRequest request, String ip) {
        limitByIp(ip);
        SocialIdentity id = verifiers.get(AuthMethod.GOOGLE).verify(request.idToken(), null);
        return proceed(id, null, null, request.deviceLabel(), null, null);
    }

    @Override
    public SocialSignInResponse signInWithApple(AppleSignInRequest request, String ip) {
        limitByIp(ip);
        return appleSignIn(request, null);
    }

    @Override
    public SocialSignInResponse signInWithAppleHandoff(AppleHandoffRequest request, String ip) {
        // The limit comes first: a request that is turned away must not use up the one-time handoff.
        limitByIp(ip);
        AppleHandoffStore.Handoff handoff = handoffs.take(request.handoff()).orElseThrow(SocialAuthServiceImpl::invalidHandoff);
        return appleSignIn(new AppleSignInRequest(handoff.idToken(), request.rawNonce(), handoff.code(), handoff.firstName(),
                handoff.lastName(), request.deviceLabel()), androidApple.androidCallbackUrl());
    }

    /** The one Apple path: POST /auth/apple and the Android handoff both end here. Rate limit already checked by the caller. */
    private SocialSignInResponse appleSignIn(AppleSignInRequest request, String redirectUri) {
        SocialIdentity id = verifiers.get(AuthMethod.APPLE).verify(request.identityToken(), request.rawNonce());
        return proceed(id, request.authorizationCode(), redirectUri, request.deviceLabel(), request.firstName(), request.lastName());
    }

    private SocialSignInResponse proceed(SocialIdentity id, String authorizationCode, String redirectUri, String deviceLabel, String firstName, String lastName) {
        Lookup lookup = store.lookup(id);
        String refreshEnc = id.method() == AuthMethod.APPLE
                ? apple.exchangeForStorage(id.audience(), authorizationCode, redirectUri).orElse(null) : null;
        switch (lookup.kind()) {
            case EXISTING_IDENTITY -> store.touch(lookup.identityId(), id, refreshEnc);
            case LINKABLE_ACCOUNT -> store.link(lookup.accountId(), id, refreshEnc);
            case NEW_ACCOUNT -> {
                String token = signupTokens.issue(id.method(), id.subject(), id.email(), refreshEnc);
                return SocialSignInResponse.signupRequired(token, id.email(),
                        firstName != null ? firstName : id.firstName(), lastName != null ? lastName : id.lastName());
            }
        }
        return SocialSignInResponse.of(twoFactorSignIn.finish(lookup.accountId(), deviceLabel));
    }

    /** Creates the account from a signup token. Same rules as email sign-up: 18+, consents, no role. */
    @Override
    public SocialSignInResponse complete(SocialCompleteRequest request, String ip) {
        limitByIp(ip);
        legal.requireCurrent(LegalText.TERMS, request.acceptedTermsVersion());
        legal.requireCurrent(LegalText.PRIVACY, request.acceptedPrivacyVersion());
        SignupTokenService.Claims claims = signupTokens.parse(request.signupToken());
        AgePolicy.requireAdult(request.birthDate(), clock);
        if (identities.findByMethodAndSubject(claims.method(), claims.subject()).isPresent()) {
            throw AuthSupport.inUse();
        }
        if (accounts.existsByEmail(claims.email())) {
            throw accountExists();
        }
        UUID accountId;
        try {
            accountId = registrar.createSocial(new AccountRegistrar.SocialRegistration(claims.method(), claims.subject(), claims.email(),
                    claims.refreshTokenEnc(), request.firstName(), request.lastName(), request.birthDate(), request.accountType(),
                    request.acceptedTermsVersion(), request.acceptedPrivacyVersion()));
        } catch (DataIntegrityViolationException e) {
            // A parallel request won the race: the identity, or else the email, is taken now.
            throw identities.findByMethodAndSubject(claims.method(), claims.subject()).isPresent() ? AuthSupport.inUse() : accountExists();
        }
        return SocialSignInResponse.session(sessions.startSession(accountId, request.deviceLabel()));
    }

    private void limitByIp(String ip) {
        rateLimiter.check("social-ip", ip, limits.loginPerIp(), limits.loginWindow());
    }

    /** One answer for unknown, expired and used codes. */
    private static ApiException invalidHandoff() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_APPLE_HANDOFF", "The Apple sign-in could not be completed. Start again.");
    }

    private static ApiException accountExists() {
        return new ApiException(HttpStatus.CONFLICT, "ACCOUNT_EXISTS", "An account with this email already exists. Sign in again to link it.");
    }
}
