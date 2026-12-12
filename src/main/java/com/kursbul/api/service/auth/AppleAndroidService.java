package com.kursbul.api.service.auth;

/**
 * The browser side of Apple sign-in for the Android app (docs/13-auth.md "Apple sign-in on Android"): what Apple posts to
 * {@code POST /auth/apple/android-callback}. The token is not checked here; {@link SocialAuthService#signInWithAppleHandoff}
 * does that, with the app's nonce.
 */
public interface AppleAndroidService {

    /**
     * Validates {@code state} (400 INVALID_STATE, no redirect), then either parks the result and returns the address to
     * redirect to with {@code handoff} and {@code state}, or, when Apple sent {@code error} or no usable token, the
     * address with {@code error=cancelled|failed} and {@code state}. 429 when the IP is over the limit.
     *
     * @param user Apple's {@code user} form field (JSON, first sign-in only), parsed leniently; may be null
     */
    String handleCallback(String state, String error, String idToken, String code, String user, String ip);
}
