package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.SecurityProperties;
import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.RefreshTokenEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.account.RefreshTokenRepository;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.service.auth.support.TokenIssuer;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sessions = refresh token families. Any sign-in method calls {@link #startSession} to get the token pair for an
 * account (password login now, Google / Apple in part 2).
 * <ul>
 *   <li>Refresh token: 32 random bytes, Base64url, 30 days. Only HMAC-SHA256(pepper) is stored.</li>
 *   <li>Rotation: every refresh marks the old token used and issues a new one in the same family.</li>
 *   <li>Reuse detection: presenting a used or revoked token revokes the whole family.</li>
 * </ul>
 */
@Service
public class SessionServiceImpl implements SessionService {

    static final String HASH_PURPOSE = "refresh";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RefreshTokenRepository refreshTokens;
    private final AccountRepository accounts;
    private final TokenIssuer tokenIssuer;
    private final TokenHasher hasher;
    private final SecurityProperties props;
    private final Clock clock;
    private final ActivityLogService activity;

    public SessionServiceImpl(RefreshTokenRepository refreshTokens, AccountRepository accounts, TokenIssuer tokenIssuer,
                              TokenHasher hasher, SecurityProperties props, Clock clock, ActivityLogService activity) {
        this.activity = activity;
        this.refreshTokens = refreshTokens;
        this.accounts = accounts;
        this.tokenIssuer = tokenIssuer;
        this.hasher = hasher;
        this.props = props;
        this.clock = clock;
    }

    /** Starts a new session (a new token family) for an account that has just proved who it is. */
    @Override
    @Transactional
    public AuthResponse startSession(UUID accountId, String deviceLabel) {
        AccountEntity account = accounts.findById(accountId).orElseThrow(SessionServiceImpl::invalidRefresh);
        if (account.getAccountType() == AccountType.ADMIN) {
            // "Logins to admin tools" (doc 11), whatever the sign-in method. Ids only.
            activity.record(accountId, ActorRole.ADMIN, null, accountId, ActivityActions.ADMIN_LOGIN, ActivityActions.TARGET_ACCOUNT, accountId, null);
        }
        return issue(account, UUID.randomUUID(), deviceLabel);
    }

    /** Exchanges a refresh token for a new pair. The old token can never be used again. */
    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public AuthResponse rotate(String rawRefreshToken, String deviceLabel) {
        Instant now = clock.instant();
        RefreshTokenEntity token = refreshTokens.findByTokenHash(hasher.hash(HASH_PURPOSE, rawRefreshToken))
                .orElseThrow(SessionServiceImpl::invalidRefresh);
        if (token.getUsedAt() != null || token.getRevokedAt() != null) {
            // Reuse of an old token: someone may have copied it. Kill the whole family (committed: noRollbackFor).
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw invalidRefresh();
        }
        if (!token.getExpiresAt().isAfter(now)) {
            throw invalidRefresh();
        }
        AccountEntity account = token.getAccount();
        if (account.getStatus() != AccountStatus.ACTIVE) {
            refreshTokens.revokeFamily(token.getFamilyId(), now);
            throw invalidRefresh();
        }
        token.setUsedAt(now);
        String label = deviceLabel != null ? deviceLabel : token.getDeviceLabel();
        return issue(account, token.getFamilyId(), label);
    }

    /** Logout: revokes the family of this refresh token, if it belongs to the account. Unknown tokens are ignored. */
    @Override
    @Transactional
    public void logout(UUID accountId, String rawRefreshToken) {
        Optional<RefreshTokenEntity> token = refreshTokens.findByTokenHash(hasher.hash(HASH_PURPOSE, rawRefreshToken));
        token.filter(t -> t.getAccount().getId().equals(accountId))
                .ifPresent(t -> refreshTokens.revokeFamily(t.getFamilyId(), clock.instant()));
    }

    /**
     * Ends every session of the account: revokes all refresh tokens and bumps the token version, so every
     * access token already issued stops working at once. Used by "log out everywhere", password change / reset.
     */
    @Override
    @Transactional
    public void revokeAll(UUID accountId) {
        refreshTokens.revokeAllForAccount(accountId, clock.instant());
        accounts.bumpTokenVersion(accountId);
    }

    private AuthResponse issue(AccountEntity account, UUID familyId, String deviceLabel) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setAccount(account);
        entity.setFamilyId(familyId);
        entity.setTokenHash(hasher.hash(HASH_PURPOSE, raw));
        entity.setExpiresAt(clock.instant().plus(props.refreshTokenTtl()));
        entity.setDeviceLabel(deviceLabel);
        refreshTokens.save(entity);

        TokenIssuer.AccessToken access = tokenIssuer.issueAccessToken(account, familyId);
        return new AuthResponse(access.value(), raw, access.expiresInSeconds(), account.getId(), account.getEmailVerifiedAt() != null);
    }

    private static ApiException invalidRefresh() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN", "The refresh token is not valid. Please log in again.");
    }
}
