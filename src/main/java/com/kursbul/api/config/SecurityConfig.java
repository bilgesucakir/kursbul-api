package com.kursbul.api.config;

import com.kursbul.api.security.AccountJwtAuthenticationConverter;
import com.kursbul.api.security.AdminTwoFactorFilter;
import com.kursbul.api.security.EmailVerifiedFilter;
import com.kursbul.api.security.RequestSizeLimitFilter;
import com.kursbul.api.security.RestAccessDeniedHandler;
import com.kursbul.api.security.RestAuthenticationEntryPoint;
import com.kursbul.api.service.auth.AdminTwoFactorService;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stateless bearer-token API. No cookies and no sessions, so CSRF protection is off (there is no ambient credential
 * to abuse). Default deny: everything needs a valid token except the public list below.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();

    private static final String APPLE_ANDROID_CALLBACK = "/api/v1/auth/apple/android-callback";
    /** Apple's form is a few KB (an identity token is about 1.5 KB). */
    private static final long APPLE_CALLBACK_MAX_BYTES = 16 * 1024;

    /** Public: no token needed. Includes Google / Apple sign-in, Apple's server-to-server notifications and the public search routes. */
    private static RequestMatcher publicEndpoints() {
        return new OrRequestMatcher(
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/register"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/login"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/refresh"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/2fa/verify"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/password-reset/request"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/password-reset/confirm"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/google"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/apple"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/social/complete"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/apple/notifications"),
                // Apple sign-in for Android (docs/13): the browser form post from Apple, and the app collecting it.
                PATHS.matcher(HttpMethod.POST, APPLE_ANDROID_CALLBACK),
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/apple/handoff"),
                // App Store Server Notifications V2 (docs/27): called by Apple, no token; the signed payload is verified.
                PATHS.matcher(HttpMethod.POST, "/api/v1/store/apple/notifications"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/store/google/notifications"),
                PATHS.matcher(HttpMethod.GET, "/actuator/health"),
                // robots.txt for search engines (RobotsController): which public read endpoints may be fetched.
                PATHS.matcher(HttpMethod.GET, "/robots.txt"),
                // Reference lists (doc 14): cities, districts, branches, enums. The public search needs them for its filters.
                PATHS.matcher(HttpMethod.GET, "/api/v1/reference/**"),
                // Current legal text versions (docs/26): the sign-up screens need them before there is a token.
                PATHS.matcher(HttpMethod.GET, "/api/v1/legal/versions"),
                // Public search and public pages (doc 18): read only, GET only.
                PATHS.matcher(HttpMethod.GET, "/api/v1/courses/search"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/courses/map"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/courses/map/clusters"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/courses/*/public"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/providers/search"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/providers/*/public"),
                // Anonymous funnel beacons of the public course page (doc 22): POST only, these two exact paths.
                PATHS.matcher(HttpMethod.POST, "/api/v1/courses/*/events/contact-tap"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/courses/*/events/apply-start"));
    }

    /** Allowed for a logged-in account whose email is not verified yet. Everything else needs EMAIL_VERIFIED. */
    private static RequestMatcher allowedWhenUnverified() {
        return new OrRequestMatcher(
                PATHS.matcher(HttpMethod.POST, "/api/v1/auth/logout"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/accounts/*/email-verification/confirm"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/accounts/*/email-verification/resend"),
                PATHS.matcher(HttpMethod.GET, "/api/v1/accounts/*"),
                PATHS.matcher(HttpMethod.POST, "/api/v1/accounts/*/deletion-code"),
                PATHS.matcher(HttpMethod.DELETE, "/api/v1/accounts/*"));
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtDecoder jwtDecoder, AccountJwtAuthenticationConverter converter,
                                    RestAuthenticationEntryPoint entryPoint, RestAccessDeniedHandler deniedHandler,
                                    SecurityProperties securityProperties, AdminProperties adminProperties,
                                    AdminTwoFactorService twoFactor) throws Exception {
        RequestMatcher publicMatcher = publicEndpoints();
        DefaultBearerTokenResolver defaultResolver = new DefaultBearerTokenResolver();
        // A client may send a stale access token to a public endpoint (typically /auth/refresh). Ignore it there,
        // instead of failing the request with 401.
        BearerTokenResolver resolver = request -> publicMatcher.matches(request) ? null : defaultResolver.resolve(request);

        http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(withoutCorsForAppleCallback(corsConfigurationSource(securityProperties))))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .requestCache(rc -> rc.disable())
                .headers(h -> h
                        .contentSecurityPolicy(csp -> csp.policyDirectives("default-src 'none'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        // No API URL belongs in search results (Search Console listed https://api.kursbul.app/ as a 401 page).
                        .addHeaderWriter(new StaticHeadersWriter("X-Robots-Tag", "noindex, nofollow")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(publicMatcher).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .bearerTokenResolver(resolver)
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(deniedHandler)
                        .jwt(j -> j.decoder(jwtDecoder).jwtAuthenticationConverter(converter)))
                .exceptionHandling(e -> e.authenticationEntryPoint(entryPoint).accessDeniedHandler(deniedHandler))
                // Not a Spring bean on purpose: a Filter bean would also be registered in the servlet container.
                .addFilterBefore(new RequestSizeLimitFilter(PATHS.matcher(HttpMethod.POST, APPLE_ANDROID_CALLBACK), APPLE_CALLBACK_MAX_BYTES),
                        BearerTokenAuthenticationFilter.class)
                .addFilterAfter(new EmailVerifiedFilter(allowedWhenUnverified()), BearerTokenAuthenticationFilter.class)
                // Admin routes need an admin with two-factor on (docs 13, 23); 403 ADMIN_2FA_REQUIRED sends the web to the enrolment.
                .addFilterAfter(new AdminTwoFactorFilter(PATHS.matcher("/api/v1/admin/**"), adminProperties.require2fa(), twoFactor::isEnabled),
                        EmailVerifiedFilter.class);
        return http.build();
    }

    /**
     * The Apple callback is a plain browser form post from appleid.apple.com: it carries an Origin header, and with a
     * CORS list set Spring would answer 403 "Invalid CORS request". The route has no CORS config at all (it needs none:
     * the answer is a redirect nobody reads from a script).
     */
    private static CorsConfigurationSource withoutCorsForAppleCallback(CorsConfigurationSource inner) {
        RequestMatcher callback = PATHS.matcher(HttpMethod.POST, APPLE_ANDROID_CALLBACK);
        return request -> callback.matches(request) ? null : inner.getCorsConfiguration(request);
    }

    /** CORS: only the origins listed in CORS_ALLOWED_ORIGINS. Empty (the default) means no cross-origin access. */
    @Bean
    CorsConfigurationSource corsConfigurationSource(SecurityProperties props) {
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        List<String> origins = props.corsAllowedOrigins().stream().map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (!origins.isEmpty()) {
            CorsConfiguration config = new CorsConfiguration();
            config.setAllowedOrigins(origins);
            // PATCH: the admin edits (doc 23 section 6), called from the web admin panel.
            config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
            config.setAllowedHeaders(List.of("Authorization", "Content-Type"));
            config.setExposedHeaders(List.of("Content-Disposition")); // the file name of the exports (doc 24)
            config.setAllowCredentials(false);
            config.setMaxAge(3600L);
            source.registerCorsConfiguration("/**", config);
        }
        return source;
    }
}
