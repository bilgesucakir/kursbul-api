package com.kursbul.api.util.auth;

import com.kursbul.api.exception.ApiException;
import org.springframework.http.HttpStatus;

/** Static helpers shared by the auth services. */
public final class AuthSupport {

    private AuthSupport() {
    }

    public static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_OR_EXPIRED_CODE", "The code is wrong or has expired.");
    }

    public static ApiException inUse() {
        return new ApiException(HttpStatus.CONFLICT, "IDENTITY_IN_USE", "This sign-in already belongs to an account.");
    }
}
