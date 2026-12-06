package com.kursbul.api.client;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.ECDSAVerifier;
import com.nimbusds.jose.util.Base64;
import com.nimbusds.jwt.SignedJWT;
import java.io.ByteArrayInputStream;
import java.security.GeneralSecurityException;
import java.security.PublicKey;
import java.security.cert.CertPath;
import java.security.cert.CertPathValidator;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.PKIXCertPathChecker;
import java.security.cert.PKIXParameters;
import java.security.cert.TrustAnchor;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Verifies the signed data of the App Store (Server Notifications V2 and StoreKit 2 transactions), docs/27. A JWS is
 * accepted only when all of these hold:
 * <ul>
 *   <li>the header algorithm is {@code ES256} and {@code x5c} holds the leaf and the intermediate certificate (a third
 *       one, the root, must be exactly the trusted root);</li>
 *   <li>the chain validates up to the trusted Apple root, at the {@code signedDate} of the payload (no online
 *       revocation check, no network);</li>
 *   <li>the leaf carries Apple's receipt-signing OID {@code 1.2.840.113635.100.6.11.1} and the intermediate carries
 *       {@code 1.2.840.113635.100.6.2.1};</li>
 *   <li>the ES256 signature is valid for the leaf key.</li>
 * </ul>
 * Never logs or returns the data. Everything that goes wrong is an {@link InvalidSignedDataException}.
 */
@Component
public class AppleSignedDataVerifier {

    static final String LEAF_OID = "1.2.840.113635.100.6.11.1";
    static final String INTERMEDIATE_OID = "1.2.840.113635.100.6.2.1";
    private static final int MAX_LENGTH = 60_000;
    private static final Duration FUTURE_SKEW = Duration.ofMinutes(10);

    private final AppleTrustedRoot trustedRoot;
    private final Clock clock;

    public AppleSignedDataVerifier(AppleTrustedRoot trustedRoot, Clock clock) {
        this.trustedRoot = trustedRoot;
        this.clock = clock;
    }

    public AppleSignedPayload verify(String jws) {
        if (jws == null || jws.isBlank() || jws.length() > MAX_LENGTH) {
            throw new InvalidSignedDataException("Signed data missing or too long.");
        }
        try {
            SignedJWT jwt = SignedJWT.parse(jws.trim());
            JWSHeader header = jwt.getHeader();
            if (!JWSAlgorithm.ES256.equals(header.getAlgorithm())) {
                throw new InvalidSignedDataException("Unexpected algorithm.");
            }
            Map<String, Object> claims = jwt.getPayload().toJSONObject();
            if (claims == null) {
                throw new InvalidSignedDataException("Payload is not JSON.");
            }
            Instant now = clock.instant();
            Object signedDate = claims.get("signedDate");
            Instant at = signedDate instanceof Number n ? Instant.ofEpochMilli(n.longValue()) : now;
            if (at.isAfter(now.plus(FUTURE_SKEW))) {
                throw new InvalidSignedDataException("Signed date is in the future.");
            }
            PublicKey leafKey = verifyChain(header.getX509CertChain(), at);
            if (!(leafKey instanceof ECPublicKey ec) || !jwt.verify(new ECDSAVerifier(ec))) {
                throw new InvalidSignedDataException("Signature is not valid.");
            }
            return new AppleSignedPayload(claims);
        } catch (ParseException | JOSEException | GeneralSecurityException | RuntimeException e) {
            if (e instanceof InvalidSignedDataException invalid) {
                throw invalid;
            }
            throw new InvalidSignedDataException("Signed data is not valid.", e);
        }
    }

    /** Validates the x5c chain and returns the leaf public key. */
    private PublicKey verifyChain(List<Base64> x5c, Instant at) throws GeneralSecurityException {
        if (x5c == null || x5c.size() < 2 || x5c.size() > 3) {
            throw new InvalidSignedDataException("Certificate chain missing or wrong length.");
        }
        CertificateFactory factory = CertificateFactory.getInstance("X.509");
        List<X509Certificate> certs = new ArrayList<>();
        for (Base64 encoded : x5c) {
            certs.add((X509Certificate) factory.generateCertificate(new ByteArrayInputStream(encoded.decode())));
        }
        X509Certificate root = trustedRoot.certificate();
        if (certs.size() == 3 && !java.util.Arrays.equals(certs.get(2).getEncoded(), root.getEncoded())) {
            throw new InvalidSignedDataException("The root certificate is not the trusted one.");
        }
        X509Certificate leaf = certs.get(0);
        X509Certificate intermediate = certs.get(1);
        if (leaf.getExtensionValue(LEAF_OID) == null || intermediate.getExtensionValue(INTERMEDIATE_OID) == null) {
            throw new InvalidSignedDataException("Apple certificate extensions missing.");
        }
        CertPath path = factory.generateCertPath(List.of(leaf, intermediate));
        PKIXParameters params = new PKIXParameters(Set.of(new TrustAnchor(root, null)));
        params.setRevocationEnabled(false);
        params.setDate(Date.from(at));
        params.addCertPathChecker(new AppleExtensionChecker());
        CertPathValidator.getInstance("PKIX").validate(path, params);
        return leaf.getPublicKey();
    }

    /** Apple's two marker extensions are critical on some certificates: tell the validator they are understood. */
    private static final class AppleExtensionChecker extends PKIXCertPathChecker {

        @Override
        public void init(boolean forward) {
            // No state.
        }

        @Override
        public boolean isForwardCheckingSupported() {
            return false;
        }

        @Override
        public Set<String> getSupportedExtensions() {
            return Set.of(LEAF_OID, INTERMEDIATE_OID);
        }

        @Override
        public void check(Certificate cert, Collection<String> unresolvedCritExts) {
            unresolvedCritExts.remove(LEAF_OID);
            unresolvedCritExts.remove(INTERMEDIATE_OID);
        }
    }
}
