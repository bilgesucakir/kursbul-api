package com.kursbul.api.controller.auth;

import com.kursbul.api.dto.auth.AppleNotificationRequest;
import com.kursbul.api.dto.auth.AppleSignInRequest;
import com.kursbul.api.dto.auth.GoogleSignInRequest;
import com.kursbul.api.dto.auth.SocialCompleteRequest;
import com.kursbul.api.dto.auth.SocialSignInResponse;
import com.kursbul.api.service.auth.AppleNotificationService;
import com.kursbul.api.service.auth.SocialAuthService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Sign in with Google / Apple and Apple's notifications. All public (SecurityConfig) and rate limited per IP. */
@Tag(name = "Social sign-in", description = "Sign in with Google and Apple")
@RestController
@RequestMapping(path = "/api/v1/auth", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
public class SocialAuthController {

    private final SocialAuthService socialAuth;
    private final AppleNotificationService notifications;

    public SocialAuthController(SocialAuthService socialAuth, AppleNotificationService notifications) {
        this.socialAuth = socialAuth;
        this.notifications = notifications;
    }

    @Operation(summary = "Sign in with a Google ID token")
    @PostMapping("/google")
    public SocialSignInResponse google(@Valid @RequestBody GoogleSignInRequest request, HttpServletRequest http) {
        return socialAuth.signInWithGoogle(request, ClientIp.of(http));
    }

    @Operation(summary = "Sign in with an Apple identity token")
    @PostMapping("/apple")
    public SocialSignInResponse apple(@Valid @RequestBody AppleSignInRequest request, HttpServletRequest http) {
        return socialAuth.signInWithApple(request, ClientIp.of(http));
    }

    @Operation(summary = "Finish a social sign-up with the signup token")
    @PostMapping("/social/complete")
    public SocialSignInResponse complete(@Valid @RequestBody SocialCompleteRequest request, HttpServletRequest http) {
        return socialAuth.complete(request, ClientIp.of(http));
    }

    /** Called by Apple, not by our apps. 200 for every valid payload. */
    @Operation(summary = "Apple server-to-server notification (Apple only)")
    @PostMapping("/apple/notifications")
    public void appleNotification(@Valid @RequestBody AppleNotificationRequest request, HttpServletRequest http) {
        notifications.handle(request.payload(), ClientIp.of(http));
    }
}
