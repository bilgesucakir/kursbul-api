package com.kursbul.api.dto.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * Answer of {@code POST /auth/login}. {@code result} is SESSION (the token pair of {@link AuthResponse}) or TWO_FACTOR_REQUIRED
 * (an admin with two-factor on: only a short-lived {@code challengeToken}, to be sent with the code to {@code POST /auth/2fa/verify}).
 * Fields that do not apply are left out of the JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LoginResponse(
        SocialSignInResponse.Result result,
        String accessToken,
        String refreshToken,
        Long accessTokenExpiresIn,
        UUID accountId,
        Boolean emailVerified,
        String challengeToken,
        Long challengeExpiresIn) {

    public static LoginResponse of(SignInResult r) {
        if (r.isChallenge()) {
            return new LoginResponse(SocialSignInResponse.Result.TWO_FACTOR_REQUIRED, null, null, null, null, null, r.challengeToken(), r.challengeExpiresIn());
        }
        AuthResponse a = r.session();
        return new LoginResponse(SocialSignInResponse.Result.SESSION, a.accessToken(), a.refreshToken(), a.accessTokenExpiresIn(), a.accountId(),
                a.emailVerified(), null, null);
    }

    @Override
    public String toString() {
        return "LoginResponse[hidden]";
    }
}
