package com.kursbul.api.service.account.impl;

import com.kursbul.api.client.SocialVerifiers;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.account.IdentityResponse;
import com.kursbul.api.dto.account.LinkAppleRequest;
import com.kursbul.api.dto.account.LinkGoogleRequest;
import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AuthIdentityRepository;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.account.IdentityService;
import com.kursbul.api.service.auth.AppleTokenService;
import com.kursbul.api.service.auth.SocialAccountStore;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The sign-in methods of the signed-in account: list, link Google / Apple, unlink. Ownership is checked by the
 * controller (@access.isSelf); linking needs a verified email (SecurityConfig allow-list).
 */
@Service
public class IdentityServiceImpl implements IdentityService {

    private final AuthIdentityRepository identities;
    private final SocialAccountStore store;
    private final SocialVerifiers verifiers;
    private final AppleTokenService apple;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;

    public IdentityServiceImpl(AuthIdentityRepository identities, SocialAccountStore store, SocialVerifiers verifiers,
                               AppleTokenService apple, RateLimiter rateLimiter, RateLimitProperties limits) {
        this.identities = identities;
        this.store = store;
        this.verifiers = verifiers;
        this.apple = apple;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
    }

    @Override
    @Transactional(readOnly = true)
    public List<IdentityResponse> list(UUID accountId) {
        return identities.findByAccount_Id(accountId).stream()
                .sorted(Comparator.comparing(AuthIdentityEntity::getCreatedAt))
                .map(IdentityResponse::of).toList();
    }

    @Override
    public IdentityResponse linkGoogle(UUID accountId, LinkGoogleRequest request, String ip) {
        limit(accountId, ip);
        SocialIdentity id = verifiers.get(AuthMethod.GOOGLE).verify(request.idToken(), null);
        return IdentityResponse.of(store.link(accountId, id, null));
    }

    @Override
    public IdentityResponse linkApple(UUID accountId, LinkAppleRequest request, String ip) {
        limit(accountId, ip);
        SocialIdentity id = verifiers.get(AuthMethod.APPLE).verify(request.identityToken(), request.rawNonce());
        String refreshEnc = apple.exchangeForStorage(id.audience(), request.authorizationCode()).orElse(null);
        return IdentityResponse.of(store.link(accountId, id, refreshEnc));
    }

    /** Removes a Google / Apple sign-in. The last way to log in cannot be removed. Unlinking Apple revokes its token. */
    @Override
    @Transactional
    public void unlink(UUID accountId, UUID identityId) {
        AuthIdentityEntity identity = identities.findByIdAndAccount_Id(identityId, accountId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Not found."));
        if (identity.getMethod() == AuthMethod.EMAIL_PASSWORD) {
            throw new ApiException(HttpStatus.CONFLICT, "PASSWORD_NOT_UNLINKABLE", "The password sign-in cannot be removed here.");
        }
        if (identities.countByAccount_Id(accountId) <= 1) {
            throw new ApiException(HttpStatus.CONFLICT, "LAST_LOGIN_METHOD", "This is your only way to log in, so it cannot be removed.");
        }
        if (identity.getMethod() == AuthMethod.APPLE) {
            apple.revoke(identity);
        }
        identities.delete(identity);
    }

    private void limit(UUID accountId, String ip) {
        rateLimiter.check("social-ip", ip, limits.loginPerIp(), limits.loginWindow());
        rateLimiter.check("social-account", accountId.toString(), limits.loginPerAccount(), limits.loginWindow());
    }
}
