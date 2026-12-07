package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.AuthResponse;
import com.kursbul.api.dto.auth.LoginRequest;
import com.kursbul.api.dto.auth.RefreshRequest;
import com.kursbul.api.dto.auth.RegisterRequest;
import com.kursbul.api.dto.auth.SignInResult;
import com.kursbul.api.dto.auth.TwoFactorVerifyRequest;
import java.util.UUID;

/**
 * Sign-up, login, refresh and logout with email and password.
 * <p>This class is not transactional on purpose: password hashing (slow, memory hungry) must not hold a database
 * connection. Each database step runs in its own short transaction in the collaborating services.
 */
public interface AuthService {

    /**
     * Sign-up. The answer is the same whether the email is new or already registered (no account enumeration):
     * the controller returns 202 "check your email" in both cases. For an existing email nothing is sent and
     * nothing is changed; the password is still hashed so the response time is similar.
     */
    void register(RegisterRequest request, String ip);

    /** Same error and similar timing for an unknown email and a wrong password. */
    SignInResult login(LoginRequest request, String ip);

    /** Second step of an admin sign-in (docs 13, 23): the challenge token and a code give the normal token response. */
    AuthResponse verifyTwoFactor(TwoFactorVerifyRequest request, String ip);

    AuthResponse refresh(RefreshRequest request, String ip);

    void logout(UUID accountId, String refreshToken);
}
