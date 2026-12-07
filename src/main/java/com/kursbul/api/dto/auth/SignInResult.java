package com.kursbul.api.dto.auth;

/**
 * What a first-factor sign-in (password, Google, Apple) ends with: a session, or for an admin with two-factor on a challenge
 * that {@code POST /auth/2fa/verify} turns into a session. Exactly one of the two is set.
 */
public record SignInResult(AuthResponse session, String challengeToken, long challengeExpiresIn) {

    public static SignInResult session(AuthResponse session) {
        return new SignInResult(session, null, 0);
    }

    public static SignInResult challenge(String challengeToken, long challengeExpiresIn) {
        return new SignInResult(null, challengeToken, challengeExpiresIn);
    }

    public boolean isChallenge() {
        return challengeToken != null;
    }

    @Override
    public String toString() {
        return "SignInResult[hidden]";
    }
}
