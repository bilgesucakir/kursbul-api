package com.kursbul.api.client;

import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.exception.ApiException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

/** Checks shared by both providers: signature (RS256), issuer, audience, exp / iat with a small clock skew. */
abstract class AbstractSocialTokenVerifier implements SocialTokenVerifier {

    private static final Logger log = LoggerFactory.getLogger(AbstractSocialTokenVerifier.class);

    private final JwtDecoder decoder;
    private final Set<String> issuers;
    private final List<String> clientIds;
    private final SocialProperties props;
    private final Clock clock;

    AbstractSocialTokenVerifier(JwtDecoder decoder, Set<String> issuers, List<String> clientIds, SocialProperties props, Clock clock) {
        this.decoder = decoder;
        this.issuers = issuers;
        this.clientIds = clientIds;
        this.props = props;
        this.clock = clock;
    }

    /** The verified token plus the client id (audience) it was issued for. */
    record Checked(Jwt jwt, String audience) {
    }

    Checked check(String token) {
        if (clientIds.isEmpty()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "PROVIDER_NOT_CONFIGURED", "This sign-in method is not available.");
        }
        if (token == null || token.isBlank()) {
            throw invalid();
        }
        Jwt jwt;
        try {
            jwt = decoder.decode(token);
        } catch (BadJwtException e) {
            throw invalid();
        } catch (RuntimeException e) {
            // Most likely the provider's key set could not be fetched. No details to the client, type only to the log.
            log.warn("Social token check failed: {}", e.getClass().getSimpleName());
            throw invalid();
        }
        Object iss = jwt.getClaim("iss");
        if (iss == null || !issuers.contains(iss.toString())) {
            throw invalid();
        }
        String audience = jwt.getAudience() == null ? null : jwt.getAudience().stream().filter(clientIds::contains).findFirst().orElse(null);
        if (audience == null) {
            throw invalid();
        }
        Instant now = clock.instant();
        Instant exp = jwt.getExpiresAt();
        Instant iat = jwt.getIssuedAt();
        if (exp == null || iat == null || !exp.plus(props.clockSkew()).isAfter(now) || iat.minus(props.clockSkew()).isAfter(now)) {
            throw invalid();
        }
        String sub = jwt.getSubject();
        if (sub == null || sub.isBlank() || sub.length() > 255) {
            throw invalid();
        }
        return new Checked(jwt, audience);
    }

    static ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SOCIAL_TOKEN", "The sign-in token is not valid.");
    }

    static boolean truthy(Object value) {
        return Boolean.TRUE.equals(value) || "true".equalsIgnoreCase(String.valueOf(value));
    }

    /** Trim, drop control characters and angle brackets (same rule as the sign-up form), at most 100 characters. */
    static String cleanName(Object value) {
        if (!(value instanceof String s)) {
            return null;
        }
        String t = s.replaceAll("[\\p{Cntrl}<>]", "").trim();
        if (t.length() > 100) {
            t = t.substring(0, 100).trim();
        }
        return t.isEmpty() ? null : t;
    }

    static String cleanEmail(Object value) {
        if (!(value instanceof String s)) {
            return null;
        }
        String t = s.trim().toLowerCase(java.util.Locale.ROOT);
        return t.isEmpty() || t.length() > 254 ? null : t;
    }
}
