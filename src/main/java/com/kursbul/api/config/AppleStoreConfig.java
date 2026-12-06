package com.kursbul.api.config;

import com.kursbul.api.client.AppleTrustedRoot;
import java.io.IOException;
import java.io.InputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;

/**
 * The trusted root for the App Store signed data: the Apple Root CA - G3 certificate bundled in
 * {@code src/main/resources/apple/AppleRootCA-G3.cer}. The SHA-256 fingerprint is checked at startup, so a swapped
 * file stops the application instead of trusting another root (docs/27-api-membership.md).
 */
@Configuration
public class AppleStoreConfig {

    static final String RESOURCE = "apple/AppleRootCA-G3.cer";
    /** SHA-256 of the Apple Root CA - G3 certificate, verified by the owner against Apple's published value. */
    static final String SHA256_FINGERPRINT = "63343ABFB89A6A03EBB57E9B3F5FA7BE7C4F5C756F3017B3A8C488C3653E9179";

    @Bean
    AppleTrustedRoot appleTrustedRoot() {
        return new AppleTrustedRoot(loadBundledRoot());
    }

    /** Loads the bundled certificate and fails with an IllegalStateException when its fingerprint is not the expected one. */
    public static X509Certificate loadBundledRoot() {
        try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
            X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(in);
            String actual = HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(cert.getEncoded()));
            if (!SHA256_FINGERPRINT.equals(actual)) {
                throw new IllegalStateException("The bundled Apple root certificate does not have the expected SHA-256 fingerprint.");
            }
            return cert;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("The bundled Apple root certificate could not be read.", e);
        }
    }
}
