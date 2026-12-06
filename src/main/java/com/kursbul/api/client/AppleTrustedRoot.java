package com.kursbul.api.client;

import java.security.cert.X509Certificate;

/**
 * The one root certificate that Apple's signed store data must chain to. Production uses only the bundled
 * Apple Root CA - G3 (see {@code config/AppleStoreConfig}); tests provide their own root as a primary bean.
 */
public record AppleTrustedRoot(X509Certificate certificate) {
}
