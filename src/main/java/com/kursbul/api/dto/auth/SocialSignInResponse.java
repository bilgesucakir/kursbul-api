package com.kursbul.api.dto.auth;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;

/**
 * Answer of Google / Apple sign-in. {@code result} is SESSION (token pair, same fields as login), SIGNUP_REQUIRED
 * (a signup token plus the data to prefill the form) or TWO_FACTOR_REQUIRED (an admin with two-factor on: a challenge token for
 * {@code POST /auth/2fa/verify}). Fields that do not apply are left out of the JSON.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SocialSignInResponse(
        Result result,
        String accessToken,
        String refreshToken,
        Long accessTokenExpiresIn,
        UUID accountId,
        Boolean emailVerified,
        String signupToken,
        String email,
        String firstName,
        String lastName,
        String challengeToken,
        Long challengeExpiresIn) {

    public enum Result {
        SESSION,
        SIGNUP_REQUIRED,
        TWO_FACTOR_REQUIRED
    }

    public static SocialSignInResponse session(AuthResponse a) {
        return new SocialSignInResponse(Result.SESSION, a.accessToken(), a.refreshToken(), a.accessTokenExpiresIn(),
                a.accountId(), a.emailVerified(), null, null, null, null, null, null);
    }

    public static SocialSignInResponse of(SignInResult r) {
        if (r.isChallenge()) {
            return new SocialSignInResponse(Result.TWO_FACTOR_REQUIRED, null, null, null, null, null, null, null, null, null,
                    r.challengeToken(), r.challengeExpiresIn());
        }
        return session(r.session());
    }

    public static SocialSignInResponse signupRequired(String signupToken, String email, String firstName, String lastName) {
        return new SocialSignInResponse(Result.SIGNUP_REQUIRED, null, null, null, null, null, signupToken, email, firstName, lastName, null, null);
    }

    @Override
    public String toString() {
        return "SocialSignInResponse[hidden]";
    }
}
