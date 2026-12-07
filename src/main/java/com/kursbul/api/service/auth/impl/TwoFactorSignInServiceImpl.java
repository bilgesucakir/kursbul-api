package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.dto.auth.SignInResult;
import com.kursbul.api.dto.auth.TwoFactorVerifyRequest;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AdminRecoveryCodeEntity;
import com.kursbul.api.entity.account.AdminTwoFactorEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AdminRecoveryCodeRepository;
import com.kursbul.api.repository.account.AdminTwoFactorRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.auth.AdminTwoFactorService;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.service.auth.TwoFactorSignInService;
import com.kursbul.api.service.auth.support.TwoFactorChallengeTokens;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.auth.RecoveryCodes;
import com.kursbul.api.util.auth.Totp;
import java.time.Clock;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** See {@link TwoFactorSignInService}. */
@Service
public class TwoFactorSignInServiceImpl implements TwoFactorSignInService {

    private static final Pattern SIX_DIGITS = Pattern.compile("^[0-9]{6}$");

    private final AccountRepository accounts;
    private final AdminTwoFactorService twoFactor;
    private final AdminTwoFactorRepository factors;
    private final AdminRecoveryCodeRepository recoveryCodes;
    private final TwoFactorChallengeTokens challenges;
    private final SessionService sessions;
    private final FieldEncryptor encryptor;
    private final TokenHasher hasher;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;

    public TwoFactorSignInServiceImpl(AccountRepository accounts, AdminTwoFactorService twoFactor, AdminTwoFactorRepository factors,
                                      AdminRecoveryCodeRepository recoveryCodes, TwoFactorChallengeTokens challenges, SessionService sessions,
                                      FieldEncryptor encryptor, TokenHasher hasher, ActivityLogService activity, RateLimiter rateLimiter,
                                      RateLimitProperties limits, Clock clock) {
        this.accounts = accounts;
        this.twoFactor = twoFactor;
        this.factors = factors;
        this.recoveryCodes = recoveryCodes;
        this.challenges = challenges;
        this.sessions = sessions;
        this.encryptor = encryptor;
        this.hasher = hasher;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    public SignInResult finish(UUID accountId, String deviceLabel) {
        AccountType type = accounts.findById(accountId).map(AccountEntity::getAccountType).orElse(null);
        if (type == AccountType.ADMIN && twoFactor.isEnabled(accountId)) {
            return SignInResult.challenge(challenges.issue(accountId), challenges.ttlSeconds());
        }
        return SignInResult.session(sessions.startSession(accountId, deviceLabel));
    }

    @Override
    @Transactional
    public AuthResponse verify(TwoFactorVerifyRequest request, String ip) {
        rateLimiter.check("2fa-ip", ip, limits.loginPerIp(), limits.loginWindow());
        UUID accountId = challenges.parse(request.challengeToken()).orElseThrow(TwoFactorSignInServiceImpl::invalid);
        rateLimiter.check("2fa-account", accountId.toString(), limits.loginPerAccount(), limits.loginWindow());

        AccountEntity account = accounts.findById(accountId).orElseThrow(TwoFactorSignInServiceImpl::invalid);
        AdminTwoFactorEntity row = factors.findForUpdate(accountId).filter(AdminTwoFactorEntity::isEnabled).orElseThrow(TwoFactorSignInServiceImpl::invalid);
        if (account.getStatus() != AccountStatus.ACTIVE || account.getAccountType() != AccountType.ADMIN) {
            throw invalid();
        }

        String typed = request.code().trim();
        String normalised = RecoveryCodes.normalise(typed);
        if (SIX_DIGITS.matcher(typed).matches()) {
            byte[] secret = Totp.fromBase32(encryptor.decrypt(row.getSecretEnc()));
            OptionalLong step = Totp.acceptedStep(secret, typed, clock.instant(), row.getLastUsedStep());
            if (step.isEmpty()) {
                throw invalid();
            }
            row.setLastUsedStep(step.getAsLong());
        } else if (normalised.length() == RecoveryCodes.LENGTH) {
            Optional<AdminRecoveryCodeEntity> code = recoveryCodes.findByAccountIdAndCodeHashAndUsedAtIsNull(
                    accountId, hasher.hash(RecoveryCodes.HASH_PURPOSE, normalised));
            if (code.isEmpty()) {
                throw invalid();
            }
            code.get().setUsedAt(clock.instant());
            long left = recoveryCodes.countByAccountIdAndUsedAtIsNull(accountId); // the query flushes the used mark first
            activity.record(accountId, ActorRole.ADMIN, null, accountId, ActivityActions.ADMIN_2FA_RECOVERY_CODE_USED, ActivityActions.TARGET_ACCOUNT,
                    accountId, Map.of("remaining", left));
        } else {
            throw invalid();
        }
        return sessions.startSession(accountId, request.deviceLabel());
    }

    /** One answer for everything that can go wrong, so nothing tells which part was wrong. */
    private static ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_TWO_FACTOR_CODE", "The code is not valid, or the sign-in has expired. Sign in again.");
    }
}
