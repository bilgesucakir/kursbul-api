package com.kursbul.api.service.auth;

import com.kursbul.api.entity.account.AuthIdentityEntity;
import java.util.Optional;

/**
 * Keeps the Apple refresh token for an identity (encrypted) and revokes it when the identity or account goes away.
 * Stored value: FieldEncryptor( clientId + "\n" + refreshToken ). The client id is needed again for the revoke call
 * (iOS app id and web service id differ), and a schema change was not worth it for that.
 * Every failure is logged (type only, no personal data) and swallowed: Apple being down must not block sign-in or deletion.
 */
public interface AppleTokenService {

    /** @return the value for {@code provider_refresh_token_enc}, or empty (not configured, no code, or Apple failed) */
    default Optional<String> exchangeForStorage(String clientId, String authorizationCode) {
        return exchangeForStorage(clientId, authorizationCode, null);
    }

    /** With the {@code redirect_uri} the code was issued for (the Android web flow), or null. */
    Optional<String> exchangeForStorage(String clientId, String authorizationCode, String redirectUri);

    /** Revokes the stored Apple token of an identity, if there is one. Never throws. */
    void revoke(AuthIdentityEntity identity);
}
