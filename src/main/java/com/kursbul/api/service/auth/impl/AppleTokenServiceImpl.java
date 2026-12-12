package com.kursbul.api.service.auth.impl;

import com.kursbul.api.client.AppleAuthClient;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import com.kursbul.api.service.auth.AppleTokenService;
import com.kursbul.api.util.FieldEncryptor;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Keeps the Apple refresh token for an identity (encrypted) and revokes it when the identity or account goes away.
 * Stored value: FieldEncryptor( clientId + "\n" + refreshToken ). The client id is needed again for the revoke call
 * (iOS app id and web service id differ), and a schema change was not worth it for that.
 * Every failure is logged (type only, no personal data) and swallowed: Apple being down must not block sign-in or deletion.
 */
@Service
public class AppleTokenServiceImpl implements AppleTokenService {

    private static final Logger log = LoggerFactory.getLogger(AppleTokenServiceImpl.class);

    private final AppleAuthClient client;
    private final FieldEncryptor encryptor;

    public AppleTokenServiceImpl(AppleAuthClient client, FieldEncryptor encryptor) {
        this.client = client;
        this.encryptor = encryptor;
    }

    /** @return the value for {@code provider_refresh_token_enc}, or empty (not configured, no code, or Apple failed) */
    @Override
    public Optional<String> exchangeForStorage(String clientId, String authorizationCode, String redirectUri) {
        if (authorizationCode == null || authorizationCode.isBlank() || !client.isConfigured()) {
            return Optional.empty();
        }
        try {
            return client.exchangeCode(clientId, authorizationCode, redirectUri).map(token -> encryptor.encrypt(clientId + "\n" + token));
        } catch (RuntimeException e) {
            log.warn("Apple token exchange failed: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    /** Revokes the stored Apple token of an identity, if there is one. Never throws. */
    @Override
    public void revoke(AuthIdentityEntity identity) {
        String stored = identity.getProviderRefreshTokenEnc();
        if (stored == null || !client.isConfigured()) {
            return;
        }
        try {
            String plain = encryptor.decrypt(stored);
            int sep = plain.indexOf('\n');
            client.revokeRefreshToken(plain.substring(0, sep), plain.substring(sep + 1));
        } catch (RuntimeException e) {
            log.warn("Apple token revocation failed: {}", e.getClass().getSimpleName());
        }
    }
}
