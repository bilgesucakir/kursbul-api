package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.auth.TwoFactorConfirmResponse;
import com.kursbul.api.dto.auth.TwoFactorEnrolmentResponse;
import com.kursbul.api.dto.auth.TwoFactorStatusResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.AdminRecoveryCodeEntity;
import com.kursbul.api.entity.account.AdminTwoFactorEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.AdminRecoveryCodeRepository;
import com.kursbul.api.repository.account.AdminTwoFactorRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.auth.AdminTwoFactorService;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.auth.RecoveryCodes;
import com.kursbul.api.util.auth.Totp;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** See {@link AdminTwoFactorService}. The secret and the codes are never logged and never put in the activity log. */
@Service
public class AdminTwoFactorServiceImpl implements AdminTwoFactorService {

    static final String ISSUER = "Kursbul";
    static final int RECOVERY_CODES = 10;

    private final AdminTwoFactorRepository factors;
    private final AdminRecoveryCodeRepository recoveryCodes;
    private final AccountRepository accounts;
    private final FieldEncryptor encryptor;
    private final TokenHasher hasher;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final Clock clock;

    public AdminTwoFactorServiceImpl(AdminTwoFactorRepository factors, AdminRecoveryCodeRepository recoveryCodes, AccountRepository accounts,
                                     FieldEncryptor encryptor, TokenHasher hasher, ActivityLogService activity, RateLimiter rateLimiter,
                                     RateLimitProperties limits, Clock clock) {
        this.factors = factors;
        this.recoveryCodes = recoveryCodes;
        this.accounts = accounts;
        this.encryptor = encryptor;
        this.hasher = hasher;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public TwoFactorStatusResponse status(UUID accountId) {
        var row = factors.findById(accountId);
        boolean enabled = row.map(AdminTwoFactorEntity::isEnabled).orElse(false);
        boolean pending = row.isPresent() && !enabled;
        return new TwoFactorStatusResponse(enabled, pending, enabled ? recoveryCodes.countByAccountIdAndUsedAtIsNull(accountId) : 0);
    }

    @Override
    @Transactional
    public TwoFactorEnrolmentResponse startEnrolment(UUID accountId) {
        rateLimiter.check("2fa-enrol-account", accountId.toString(), limits.resendPerAccount(), limits.resendWindow());
        AccountEntity account = accounts.findById(accountId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        AdminTwoFactorEntity row = factors.findForUpdate(accountId).orElse(null);
        if (row != null && row.isEnabled()) {
            throw alreadyEnabled();
        }
        String secret = Totp.base32(Totp.newSecret());
        String encrypted = encryptor.encrypt(secret);
        if (row == null) {
            factors.save(new AdminTwoFactorEntity(accountId, encrypted));
        } else {
            row.setSecretEnc(encrypted); // an unconfirmed enrolment is replaced by the new one
            row.setLastUsedStep(0);
        }
        activity.record(accountId, ActorRole.ADMIN, null, accountId, ActivityActions.ADMIN_2FA_ENROLMENT_STARTED, ActivityActions.TARGET_ACCOUNT, accountId, null);
        return new TwoFactorEnrolmentResponse(Totp.otpauthUri(ISSUER, account.getEmail(), secret), secret);
    }

    @Override
    @Transactional
    public TwoFactorConfirmResponse confirm(UUID accountId, String code) {
        rateLimiter.check("2fa-confirm-account", accountId.toString(), limits.codeAttemptPerAccount(), limits.codeAttemptWindow());
        AdminTwoFactorEntity row = factors.findForUpdate(accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.CONFLICT, "TWO_FACTOR_NOT_STARTED", "Start the two-factor enrolment first."));
        if (row.isEnabled()) {
            throw alreadyEnabled();
        }
        byte[] secret = Totp.fromBase32(encryptor.decrypt(row.getSecretEnc()));
        OptionalLong step = Totp.acceptedStep(secret, code, clock.instant(), row.getLastUsedStep());
        if (step.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TWO_FACTOR_CODE", "The code is not correct. Check the clock of your phone and try again.");
        }
        row.setLastUsedStep(step.getAsLong());
        row.setConfirmedAt(clock.instant());
        recoveryCodes.deleteAllFor(accountId);
        List<String> shown = new ArrayList<>();
        for (int i = 0; i < RECOVERY_CODES; i++) {
            String plain = RecoveryCodes.generate();
            recoveryCodes.save(new AdminRecoveryCodeEntity(accountId, hash(plain)));
            shown.add(RecoveryCodes.display(plain));
        }
        activity.record(accountId, ActorRole.ADMIN, null, accountId, ActivityActions.ADMIN_2FA_ENABLED, ActivityActions.TARGET_ACCOUNT, accountId,
                Map.of("recoveryCodes", RECOVERY_CODES));
        return new TwoFactorConfirmResponse(shown);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isEnabled(UUID accountId) {
        return factors.existsByAccountIdAndConfirmedAtIsNotNull(accountId);
    }

    /** The hash of a recovery code (normalised text), bound to the purpose like the other codes (doc 13). */
    String hash(String normalisedCode) {
        return hasher.hash(RecoveryCodes.HASH_PURPOSE, normalisedCode);
    }

    private static ApiException alreadyEnabled() {
        return new ApiException(HttpStatus.CONFLICT, "TWO_FACTOR_ALREADY_ENABLED", "Two-factor sign-in is already on for this account.");
    }
}
