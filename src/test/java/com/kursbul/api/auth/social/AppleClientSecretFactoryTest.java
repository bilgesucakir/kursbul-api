package com.kursbul.api.auth.social;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.util.auth.AppleClientSecretFactory;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class AppleClientSecretFactoryTest {

    private static SocialProperties props(String team, String key, String pem, String path) {
        return new SocialProperties(List.of(), List.of(), team, key, pem, path, Duration.ofMinutes(10), Duration.ofSeconds(60));
    }

    private static KeyPair ec() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    private static String pem(KeyPair kp) {
        return "-----BEGIN PRIVATE KEY-----\n" + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(kp.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
    }

    @Test
    void createsAnEs256ClientSecretWithTheAppleClaims() throws Exception {
        KeyPair kp = ec();
        AppleClientSecretFactory f = AppleClientSecretFactory.create(props("TEAM123456", "KEY1234567", pem(kp), null), Clock.systemUTC());
        assertThat(f.isConfigured()).isTrue();

        SignedJWT jwt = SignedJWT.parse(f.create("com.example.app"));
        assertThat(jwt.getHeader().getAlgorithm()).isEqualTo(JWSAlgorithm.ES256);
        assertThat(jwt.getHeader().getKeyID()).isEqualTo("KEY1234567");
        assertThat(jwt.verify(new ECDSAVerifier((ECPublicKey) kp.getPublic()))).isTrue();
        assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("TEAM123456");
        assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("com.example.app");
        assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("https://appleid.apple.com");
        long lifetime = jwt.getJWTClaimsSet().getExpirationTime().getTime() - jwt.getJWTClaimsSet().getIssueTime().getTime();
        assertThat(lifetime).isLessThanOrEqualTo(300_000L);
        // The same key with literal "\n" (as some hosts store multi-line variables) works too.
        assertThat(AppleClientSecretFactory.create(props("T", "K", pem(kp).replace("\n", "\\n"), null), Clock.systemUTC()).isConfigured()).isTrue();
    }

    @Test
    void nothingSetMeansNotConfigured() {
        assertThat(AppleClientSecretFactory.create(props(null, null, null, null), Clock.systemUTC()).isConfigured()).isFalse();
        assertThat(AppleClientSecretFactory.create(props("", " ", "", ""), Clock.systemUTC()).isConfigured()).isFalse();
    }

    @Test
    void malformedOrIncompleteSettingsRefuseToStartWithoutLeakingTheKey() throws Exception {
        assertThatThrownBy(() -> AppleClientSecretFactory.create(props("T", "K", "-----BEGIN PRIVATE KEY-----\nc2VjcmV0LW5vdC1hLWtleQ==\n-----END PRIVATE KEY-----", null), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Apple private key").hasMessageNotContaining("c2VjcmV0");
        assertThatThrownBy(() -> AppleClientSecretFactory.create(props("T", "K", null, "/no/such/file.p8"), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("APPLE_PRIVATE_KEY_PATH");
        assertThatThrownBy(() -> AppleClientSecretFactory.create(props("T", null, pem(ec()), null), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("set together");
        assertThatThrownBy(() -> AppleClientSecretFactory.create(props(null, null, pem(ec()), null), Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }
}
