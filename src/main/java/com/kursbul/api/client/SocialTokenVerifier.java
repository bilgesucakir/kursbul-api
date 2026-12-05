package com.kursbul.api.client;

import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.enums.AuthMethod;

/** Verifies an ID token of one provider. Failures: 401 INVALID_SOCIAL_TOKEN, or 503 PROVIDER_NOT_CONFIGURED. */
public interface SocialTokenVerifier {

    AuthMethod method();

    /**
     * @param token    the ID token / identity token from the client
     * @param rawNonce the client's raw nonce (Apple: required, Google: ignored)
     */
    SocialIdentity verify(String token, String rawNonce);
}
