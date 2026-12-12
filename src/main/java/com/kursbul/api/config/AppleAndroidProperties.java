package com.kursbul.api.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Apple sign-in for the Android app ({@code kursbul.apple.*}, docs/13-auth.md "Apple sign-in on Android"). Android has no
 * Apple SDK, so the app opens Apple's web sign-in with the Services ID; Apple posts the result to
 * {@code androidCallbackUrl} (this API), which parks it in memory and sends the browser on to {@code androidReturnUrl}
 * (a page on the web app that opens the app). No environment variable: the defaults are the real addresses.
 *
 * @param androidReturnUrl   where the callback sends the browser (the app link page), https
 * @param androidCallbackUrl the Return URL registered at Apple for the Services ID; also the {@code redirect_uri} of the code exchange
 * @param handoffTtl         how long a handoff code works
 * @param maxHandoffs        most handoffs kept at once (the oldest is dropped first)
 */
@ConfigurationProperties("kursbul.apple")
public record AppleAndroidProperties(
        @DefaultValue("https://kursbul.app/auth/apple/android") String androidReturnUrl,
        @DefaultValue("https://api.kursbul.app/api/v1/auth/apple/android-callback") String androidCallbackUrl,
        @DefaultValue("3m") Duration handoffTtl,
        @DefaultValue("10000") int maxHandoffs) {

    public AppleAndroidProperties {
        requireAbsoluteHttp(androidReturnUrl, "kursbul.apple.android-return-url");
        requireAbsoluteHttp(androidCallbackUrl, "kursbul.apple.android-callback-url");
        if (handoffTtl.isNegative() || handoffTtl.isZero() || maxHandoffs < 1) {
            throw new IllegalStateException("kursbul.apple: handoff-ttl and max-handoffs must be positive");
        }
    }

    private static void requireAbsoluteHttp(String value, String name) {
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getFragment() != null || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))) {
                throw new IllegalStateException(name + " must be an absolute http(s) address without a fragment");
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(name + " is not a valid address");
        }
    }
}
