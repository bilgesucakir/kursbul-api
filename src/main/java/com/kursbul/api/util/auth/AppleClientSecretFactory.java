package com.kursbul.api.util.auth;

import com.kursbul.api.config.SocialProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/**
 * Builds the "client secret" Apple wants for /auth/token and /auth/revoke: an ES256 JWT signed with the .p8 key
 * (header kid = key id; iss = team id; aud = https://appleid.apple.com; sub = the client id; exp 5 minutes ahead).
 * <p>Not configured (no key settings at all) is fine: {@link #isConfigured()} is false and the exchange / revocation is
 * skipped. Settings that are set but incomplete or malformed make {@link #create} throw, so the app refuses to start.
 * Messages name the setting only, never the key.
 */
public final class AppleClientSecretFactory {

    static final String AUDIENCE = "https://appleid.apple.com";
    private static final Duration LIFETIME = Duration.ofMinutes(5);

    private final String teamId;
    private final String keyId;
    private final ECPrivateKey key;
    private final Clock clock;

    private AppleClientSecretFactory(String teamId, String keyId, ECPrivateKey key, Clock clock) {
        this.teamId = teamId;
        this.keyId = keyId;
        this.key = key;
        this.clock = clock;
    }

    public static AppleClientSecretFactory create(SocialProperties props, Clock clock) {
        boolean hasKey = notBlank(props.applePrivateKey()) || notBlank(props.applePrivateKeyPath());
        if (!hasKey && !notBlank(props.appleTeamId()) && !notBlank(props.appleKeyId())) {
            return new AppleClientSecretFactory(null, null, null, clock);
        }
        if (!hasKey || !notBlank(props.appleTeamId()) || !notBlank(props.appleKeyId())) {
            List<String> missing = new ArrayList<>();
            if (!notBlank(props.appleTeamId())) {
                missing.add("APPLE_TEAM_ID");
            }
            if (!notBlank(props.appleKeyId())) {
                missing.add("APPLE_KEY_ID");
            }
            if (!hasKey) {
                missing.add("APPLE_PRIVATE_KEY or APPLE_PRIVATE_KEY_PATH");
            }
            throw new IllegalStateException("Refusing to start: APPLE_TEAM_ID, APPLE_KEY_ID and the private key must be set together; missing: " + String.join(", ", missing));
        }
        String pem;
        if (notBlank(props.applePrivateKey())) {
            pem = props.applePrivateKey();
        } else {
            try {
                pem = Files.readString(Path.of(props.applePrivateKeyPath().trim()));
            } catch (IOException | RuntimeException e) {
                throw new IllegalStateException("Refusing to start: APPLE_PRIVATE_KEY_PATH can not be read");
            }
        }
        return new AppleClientSecretFactory(props.appleTeamId().trim(), props.appleKeyId().trim(), parse(pem), clock);
    }

    public boolean isConfigured() {
        return key != null;
    }

    public String create(String clientId) {
        if (key == null) {
            throw new IllegalStateException("Apple key is not configured");
        }
        Instant now = clock.instant();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(teamId)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(LIFETIME)))
                .audience(AUDIENCE)
                .subject(clientId)
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.ES256).keyID(keyId).build(), claims);
            jwt.sign(new ECDSASigner(key));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign the Apple client secret");
        }
    }

    private static ECPrivateKey parse(String pem) {
        try {
            // Env variables sometimes carry the line breaks as the two characters \ and n.
            String base64 = pem.replace("\\n", "\n")
                    .replaceAll("-----(BEGIN|END) [A-Z ]*-----", "")
                    .replaceAll("\\s", "");
            byte[] der = Base64.getDecoder().decode(base64);
            ECPrivateKey key = (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
            if (key.getParams().getOrder().bitLength() != 256) {
                throw new IllegalStateException("not P-256");
            }
            return key;
        } catch (Exception e) {
            throw new IllegalStateException("Refusing to start: the Apple private key (APPLE_PRIVATE_KEY / APPLE_PRIVATE_KEY_PATH) is not a valid PKCS#8 P-256 key");
        }
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
