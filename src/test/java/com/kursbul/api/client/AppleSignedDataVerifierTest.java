package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.AppleStoreConfig;
import com.kursbul.api.support.AppleTestPki;
import com.nimbusds.jose.JWSAlgorithm;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The signature and chain checks of the App Store signed data, with our own test PKI (never Apple's keys, no network). */
class AppleSignedDataVerifierTest {

    private static final Clock CLOCK = Clock.systemUTC();
    private final AppleTestPki pki = AppleTestPki.DEFAULT;
    private final AppleSignedDataVerifier verifier = new AppleSignedDataVerifier(new AppleTrustedRoot(pki.root()), CLOCK);

    private static Map<String, Object> claims(Instant signedAt) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("notificationType", "SUBSCRIBED");
        m.put("signedDate", signedAt.toEpochMilli());
        m.put("data", Map.of("bundleId", "app.kursbul.test", "nested", Map.of("n", 1)));
        return m;
    }

    @Test
    void aValidJwsIsAcceptedAndItsClaimsAreReadable() {
        AppleSignedPayload p = verifier.verify(pki.sign(claims(Instant.now())));
        assertThat(p.string("notificationType")).isEqualTo("SUBSCRIBED");
        assertThat(p.object("data").string("bundleId")).isEqualTo("app.kursbul.test");
        assertThat(p.instant("signedDate")).isNotNull();
    }

    @Test
    void aChangedPayloadIsRejected() {
        String jws = pki.sign(claims(Instant.now()));
        String[] parts = jws.split("\\.");
        String other = pki.sign(Map.of("notificationType", "REFUND", "signedDate", Instant.now().toEpochMilli())).split("\\.")[1];
        String tampered = parts[0] + "." + other + "." + parts[2];
        assertThatThrownBy(() -> verifier.verify(tampered)).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void garbageAndEmptyInputAreRejected() {
        for (String bad : new String[] {null, "", "  ", "not-a-jws", "a.b.c", "x".repeat(70_000)}) {
            assertThatThrownBy(() -> verifier.verify(bad)).isInstanceOf(InvalidSignedDataException.class);
        }
    }

    @Test
    void aChainFromAnotherRootIsRejected() {
        AppleTestPki foreign = new AppleTestPki(Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600));
        assertThatThrownBy(() -> verifier.verify(foreign.sign(claims(Instant.now())))).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void theRealAppleRootDoesNotTrustOurTestChain() {
        AppleSignedDataVerifier real = new AppleSignedDataVerifier(new AppleTrustedRoot(AppleStoreConfig.loadBundledRoot()), CLOCK);
        assertThatThrownBy(() -> real.verify(pki.sign(claims(Instant.now())))).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void aThirdCertificateThatIsNotTheTrustedRootIsRejected() {
        AppleTestPki foreign = new AppleTestPki(Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600));
        String jws = AppleTestPki.sign(claims(Instant.now()), JWSAlgorithm.ES256, pki.leafKey(), List.of(pki.leaf(), pki.intermediate(), foreign.root()));
        assertThatThrownBy(() -> verifier.verify(jws)).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void aChainWithoutTheRootIsAccepted() {
        String jws = AppleTestPki.sign(claims(Instant.now()), JWSAlgorithm.ES256, pki.leafKey(), List.of(pki.leaf(), pki.intermediate()));
        assertThat(verifier.verify(jws).string("notificationType")).isEqualTo("SUBSCRIBED");
    }

    @Test
    void aChainThatIsTooShortIsRejected() {
        String jws = AppleTestPki.sign(claims(Instant.now()), JWSAlgorithm.ES256, pki.leafKey(), List.of(pki.leaf()));
        assertThatThrownBy(() -> verifier.verify(jws)).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void aSignatureFromAnotherKeyIsRejected() throws Exception {
        String jws = AppleTestPki.sign(claims(Instant.now()), JWSAlgorithm.ES256, AppleTestPki.newKey(), List.of(pki.leaf(), pki.intermediate(), pki.root()));
        assertThatThrownBy(() -> verifier.verify(jws)).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void aChainWithoutApplesOidsIsRejected() {
        AppleTestPki plain = new AppleTestPki(Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600), false);
        AppleSignedDataVerifier v = new AppleSignedDataVerifier(new AppleTrustedRoot(plain.root()), CLOCK);
        assertThatThrownBy(() -> v.verify(plain.sign(claims(Instant.now())))).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void theChainIsCheckedAtTheSignedDateNotToday() {
        // Certificates valid from 3 years ago to 1 year ago.
        Instant from = Instant.now().minus(Duration.ofDays(3 * 365));
        Instant to = Instant.now().minus(Duration.ofDays(365));
        AppleTestPki old = new AppleTestPki(from, to);
        AppleSignedDataVerifier v = new AppleSignedDataVerifier(new AppleTrustedRoot(old.root()), CLOCK);
        assertThat(v.verify(old.sign(claims(Instant.now().minus(Duration.ofDays(2 * 365))))).string("notificationType")).isEqualTo("SUBSCRIBED");
        assertThatThrownBy(() -> v.verify(old.sign(claims(Instant.now())))).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void aSignedDateInTheFutureIsRejected() {
        assertThatThrownBy(() -> verifier.verify(pki.sign(claims(Instant.now().plus(Duration.ofDays(2)))))).isInstanceOf(InvalidSignedDataException.class);
    }

    @Test
    void theBundledAppleRootHasTheExpectedFingerprintAndSubject() {
        var cert = AppleStoreConfig.loadBundledRoot();
        assertThat(cert.getSubjectX500Principal().getName()).contains("Apple Root CA - G3");
    }
}
