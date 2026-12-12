package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.AppleHandoffRequest;
import com.kursbul.api.dto.auth.AppleSignInRequest;
import com.kursbul.api.dto.auth.GoogleSignInRequest;
import com.kursbul.api.dto.auth.SocialCompleteRequest;
import com.kursbul.api.dto.auth.SocialSignInResponse;

/**
 * Sign in with Google / Apple (doc 13). Not transactional on purpose: token verification and the Apple call are
 * network work; the database steps run in {@link SocialAccountStore} and {@link AccountRegistrar}.
 * <ol>
 *   <li>identity (method, subject) exists: account must be ACTIVE, then a session;</li>
 *   <li>no identity, the provider email matches a VERIFIED account: link, then a session (an unverified account: 409);</li>
 *   <li>otherwise SIGNUP_REQUIRED with a signup token; {@link #complete} creates the account.</li>
 * </ol>
 */
public interface SocialAuthService {

    SocialSignInResponse signInWithGoogle(GoogleSignInRequest request, String ip);

    SocialSignInResponse signInWithApple(AppleSignInRequest request, String ip);

    /**
     * Android: takes the parked Apple result by its handoff code (401 INVALID_APPLE_HANDOFF when unknown, expired or used)
     * and then does exactly what {@link #signInWithApple} does with it, plus the Android redirect address for the code exchange.
     */
    SocialSignInResponse signInWithAppleHandoff(AppleHandoffRequest request, String ip);

    /** Creates the account from a signup token. Same rules as email sign-up: 18+, consents, no role. */
    SocialSignInResponse complete(SocialCompleteRequest request, String ip);
}
