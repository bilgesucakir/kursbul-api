package com.kursbul.api.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.ECDSASigner;
import com.nimbusds.jose.util.Base64;
import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPrivateKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.bouncycastle.asn1.ASN1EncodableVector;
import org.bouncycastle.asn1.ASN1Encoding;
import org.bouncycastle.asn1.ASN1Integer;
import org.bouncycastle.asn1.ASN1ObjectIdentifier;
import org.bouncycastle.asn1.DERBitString;
import org.bouncycastle.asn1.DERNull;
import org.bouncycastle.asn1.DERSequence;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.AlgorithmIdentifier;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Certificate;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.ExtensionsGenerator;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.asn1.x509.TBSCertificate;
import org.bouncycastle.asn1.x509.Time;
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator;
import org.bouncycastle.asn1.x9.X9ObjectIdentifiers;

/**
 * A pretend Apple PKI for tests: our OWN root, intermediate and leaf (EC P-256, with Apple's two marker OIDs), built with the
 * ASN.1 classes of bcprov (no new dependency), and a signer that makes ES256 JWS like the App Store does. Nothing here is
 * Apple's; the real root is never used in tests.
 */
public final class AppleTestPki {

    public static final String LEAF_OID = "1.2.840.113635.100.6.11.1";
    public static final String INTERMEDIATE_OID = "1.2.840.113635.100.6.2.1";

    /** One PKI per test run. */
    public static final AppleTestPki DEFAULT = new AppleTestPki(Instant.now().minusSeconds(3600L * 24 * 365 * 3), Instant.now().plusSeconds(3600L * 24 * 365 * 3));

    private final KeyPair rootKey;
    private final KeyPair intermediateKey;
    private final KeyPair leafKey;
    private final X509Certificate root;
    private final X509Certificate intermediate;
    private final X509Certificate leaf;

    /** A PKI whose certificates are valid between the two instants. */
    public AppleTestPki(Instant notBefore, Instant notAfter) {
        this(notBefore, notAfter, true);
    }

    /** {@code markers} false leaves Apple's two OIDs out of the leaf and the intermediate (a chain that is not from Apple). */
    public AppleTestPki(Instant notBefore, Instant notAfter, boolean markers) {
        try {
            rootKey = newKey();
            intermediateKey = newKey();
            leafKey = newKey();
            root = certificate("CN=Test Root CA", rootKey, "CN=Test Root CA", rootKey.getPublic().getEncoded(), notBefore, notAfter, true, null);
            intermediate = certificate("CN=Test Root CA", rootKey, "CN=Test Intermediate", intermediateKey.getPublic().getEncoded(), notBefore, notAfter,
                    true, markers ? INTERMEDIATE_OID : null);
            leaf = certificate("CN=Test Intermediate", intermediateKey, "CN=Test Leaf", leafKey.getPublic().getEncoded(), notBefore, notAfter,
                    false, markers ? LEAF_OID : null);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public X509Certificate root() {
        return root;
    }

    public X509Certificate leaf() {
        return leaf;
    }

    public X509Certificate intermediate() {
        return intermediate;
    }

    /** A JWS signed with the leaf key, with the usual x5c chain [leaf, intermediate, root]. */
    public String sign(Map<String, Object> claims) {
        return sign(claims, JWSAlgorithm.ES256, leafKey, List.of(leaf, intermediate, root));
    }

    /** A JWS with a chain of the caller's choice (to test a wrong chain, algorithm or key). */
    public static String sign(Map<String, Object> claims, JWSAlgorithm alg, KeyPair signingKey, List<X509Certificate> chain) {
        try {
            List<Base64> x5c = new ArrayList<>();
            for (X509Certificate c : chain) {
                x5c.add(Base64.encode(c.getEncoded()));
            }
            JWSObject jws = new JWSObject(new JWSHeader.Builder(alg).x509CertChain(x5c).build(), new Payload(claims));
            jws.sign(new ECDSASigner((ECPrivateKey) signingKey.getPrivate()));
            return jws.serialize();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public KeyPair leafKey() {
        return leafKey;
    }

    public static KeyPair newKey() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    /** Builds an X.509 v3 certificate signed with {@code issuerKey}. {@code markerOid} (nullable) becomes a non-critical extension. */
    private static X509Certificate certificate(String issuer, KeyPair issuerKey, String subject, byte[] subjectPublicKey, Instant notBefore,
                                               Instant notAfter, boolean ca, String markerOid) throws Exception {
        AlgorithmIdentifier sigAlg = new AlgorithmIdentifier(X9ObjectIdentifiers.ecdsa_with_SHA256);
        V3TBSCertificateGenerator g = new V3TBSCertificateGenerator();
        g.setSerialNumber(new ASN1Integer(new BigInteger(64, new java.security.SecureRandom()).add(BigInteger.ONE)));
        g.setIssuer(new X500Name(issuer));
        g.setSubject(new X500Name(subject));
        g.setStartDate(new Time(Date.from(notBefore)));
        g.setEndDate(new Time(Date.from(notAfter)));
        g.setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(subjectPublicKey));
        g.setSignature(sigAlg);
        ExtensionsGenerator ext = new ExtensionsGenerator();
        ext.addExtension(Extension.basicConstraints, true, new BasicConstraints(ca));
        ext.addExtension(Extension.keyUsage, true, new KeyUsage(ca ? KeyUsage.keyCertSign | KeyUsage.cRLSign : KeyUsage.digitalSignature));
        if (markerOid != null) {
            ext.addExtension(new ASN1ObjectIdentifier(markerOid), false, DERNull.INSTANCE);
        }
        g.setExtensions(ext.generate());
        TBSCertificate tbs = g.generateTBSCertificate();

        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(issuerKey.getPrivate());
        signer.update(tbs.getEncoded(ASN1Encoding.DER));
        ASN1EncodableVector v = new ASN1EncodableVector();
        v.add(tbs);
        v.add(sigAlg);
        v.add(new DERBitString(signer.sign()));
        byte[] der = Certificate.getInstance(new DERSequence(v)).getEncoded(ASN1Encoding.DER);
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }
}
