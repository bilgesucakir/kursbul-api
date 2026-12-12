package com.kursbul.api.controller.auth;

import com.kursbul.api.dto.auth.AppleHandoffRequest;
import com.kursbul.api.dto.auth.SocialSignInResponse;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.auth.AppleAndroidService;
import com.kursbul.api.service.auth.SocialAuthService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Apple sign-in for the Android app (docs/13-auth.md "Apple sign-in on Android"). Both routes are public (SecurityConfig).
 * The callback is called by Apple's web sign-in (a browser form post), the handoff by the app.
 */
@Tag(name = "Social sign-in", description = "Sign in with Google and Apple")
@RestController
@RequestMapping("/api/v1/auth/apple")
public class AppleAndroidController {

    private final AppleAndroidService android;
    private final SocialAuthService socialAuth;

    public AppleAndroidController(AppleAndroidService android, SocialAuthService socialAuth) {
        this.android = android;
        this.socialAuth = socialAuth;
    }

    /**
     * Called by Apple (form post), not by our apps. Answers 303 to the return page; a bad {@code state} is 400 and a
     * limit hit is 429, both plain text without redirect.
     */
    @Operation(summary = "Apple web sign-in callback for the Android app (Apple only)")
    @PostMapping(path = "/android-callback", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> androidCallback(@RequestParam(required = false) String state,
                                                  @RequestParam(required = false) String error,
                                                  @RequestParam(name = "id_token", required = false) String idToken,
                                                  @RequestParam(required = false) String code,
                                                  @RequestParam(required = false) String user,
                                                  HttpServletRequest http) {
        ResponseEntity.BodyBuilder noStore = ResponseEntity.status(HttpStatus.SEE_OTHER)
                .header(HttpHeaders.CACHE_CONTROL, "no-store").header("Referrer-Policy", "no-referrer");
        try {
            String location = android.handleCallback(state, error, idToken, code, user, ClientIp.of(http));
            return noStore.location(URI.create(location)).build();
        } catch (ApiException e) {
            ResponseEntity.BodyBuilder plain = ResponseEntity.status(e.getStatus()).contentType(MediaType.TEXT_PLAIN)
                    .header(HttpHeaders.CACHE_CONTROL, "no-store").header("Referrer-Policy", "no-referrer");
            if (e.getRetryAfterSeconds() != null) {
                plain.header(HttpHeaders.RETRY_AFTER, String.valueOf(e.getRetryAfterSeconds()));
            }
            return plain.body(e.getMessage());
        }
    }

    @Operation(summary = "Finish Apple sign-in on Android with the handoff code")
    @PostMapping(path = "/handoff", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public SocialSignInResponse handoff(@Valid @RequestBody AppleHandoffRequest request, HttpServletRequest http) {
        return socialAuth.signInWithAppleHandoff(request, ClientIp.of(http));
    }
}
