package com.kursbul.api.dto.auth;

import java.util.UUID;

/** The token pair returned by login and refresh (and by Google / Apple sign-in in part 2). */
public record AuthResponse(
        String accessToken,
        String refreshToken,
        long accessTokenExpiresIn,
        UUID accountId,
        boolean emailVerified) {

    @Override
    public String toString() {
        return "AuthResponse[hidden]";
    }
}
