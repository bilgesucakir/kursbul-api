package com.kursbul.api.service.auth;

import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.exception.ApiException;

/**
 * The signup token: our own JWT (HS256, 10 minutes) that carries a verified Google / Apple identity from
 * "SIGNUP_REQUIRED" to "complete". Claims: {@code use = social_signup}, method, sub (provider subject), email, and the
 * Apple refresh token encrypted with FieldEncryptor (only when Apple gave one). It can never be used as an access token
 * (the access path demands {@code use = access}), and an access token can never be used here.
 */
public interface SignupTokenService {

    record Claims(AuthMethod method, String subject, String email, String refreshTokenEnc) {
        @Override
        public String toString() {
            return "Claims[hidden]";
        }
    }

    String issue(AuthMethod method, String subject, String email, String refreshTokenEnc);

    /** @throws ApiException 401 INVALID_SIGNUP_TOKEN for anything that is not a valid, unexpired signup token */
    Claims parse(String token);
}
