package com.kursbul.api.client;

import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Apple identity token: issuer https://appleid.apple.com, audience in APPLE_CLIENT_IDS. The {@code nonce} claim must be
 * the lowercase hex SHA-256 of the raw nonce the client sends (iOS convention), compared in constant time. The email
 * can be missing on later sign-ins; Apple emails count as verified.
 */
@Component
public class AppleTokenVerifier extends AbstractSocialTokenVerifier {

    public static final String JWKS_URI = "https://appleid.apple.com/auth/keys";
    public static final String ISSUER = "https://appleid.apple.com";

    public AppleTokenVerifier(SocialJwtDecoders decoders, SocialProperties props, Clock clock) {
        super(decoders.apple(), Set.of(ISSUER), props.appleClientIds(), props, clock);
    }

    @Override
    public AuthMethod method() {
        return AuthMethod.APPLE;
    }

    @Override
    public SocialIdentity verify(String token, String rawNonce) {
        Checked checked = check(token);
        Jwt jwt = checked.jwt();
        if (rawNonce == null || rawNonce.isBlank() || !(jwt.getClaim("nonce") instanceof String nonce)) {
            throw invalid();
        }
        byte[] expected = sha256Hex(rawNonce).getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, nonce.getBytes(StandardCharsets.UTF_8))) {
            throw invalid();
        }
        return new SocialIdentity(AuthMethod.APPLE, jwt.getSubject(), cleanEmail(jwt.getClaim("email")),
                truthy(jwt.getClaim("is_private_email")), checked.audience(), jwt.getIssuedAt(), null, null);
    }

    /** Server-to-server notification: signature, issuer, audience and expiry only (no nonce, no email). */
    public Jwt verifyNotification(String payload) {
        return check(payload).jwt();
    }

    static String sha256Hex(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
