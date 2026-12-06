package com.kursbul.api.config;

import java.util.regex.Pattern;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The current versions of the legal texts and where they are published ({@code kursbul.legal.*}, docs/26-api-legal.md).
 * The API only knows versions and addresses; the texts live on the web site. At go-live the versions change to the
 * publish date (env vars {@code LEGAL_TERMS_VERSION} and so on, see application.yml). A version must match the same
 * pattern as the request fields, otherwise the server does not start.
 *
 * @param baseUrl the site that serves the pages, no trailing slash
 */
@ConfigurationProperties("kursbul.legal")
public record LegalProperties(
        @DefaultValue("2026-12-01") String termsVersion,
        @DefaultValue("2026-12-01") String privacyVersion,
        @DefaultValue("2026-12-01") String healthConsentVersion,
        @DefaultValue("2026-12-01") String guardianVersion,
        @DefaultValue("2026-12-01") String cookiesVersion,
        @DefaultValue("https://kursbul.app") String baseUrl,
        @DefaultValue("/yasal/kullanim-kosullari") String termsPathTr,
        @DefaultValue("/yasal/aydinlatma-metni") String privacyPathTr,
        @DefaultValue("/yasal/acik-riza") String healthConsentPathTr,
        @DefaultValue("/yasal/veli-beyani") String guardianPathTr,
        @DefaultValue("/yasal/cerez-politikasi") String cookiesPathTr,
        @DefaultValue("/en/legal/terms-of-use") String termsPathEn,
        @DefaultValue("/en/legal/privacy-notice") String privacyPathEn,
        @DefaultValue("/en/legal/health-data-consent") String healthConsentPathEn,
        @DefaultValue("/en/legal/guardian-declaration") String guardianPathEn,
        @DefaultValue("/en/legal/cookie-policy") String cookiesPathEn) {

    /** The same pattern as the version fields of the request DTOs, but a value is required here. */
    private static final Pattern VERSION = Pattern.compile("^[A-Za-z0-9._-]{1,20}$");

    public LegalProperties {
        check("terms-version", termsVersion);
        check("privacy-version", privacyVersion);
        check("health-consent-version", healthConsentVersion);
        check("guardian-version", guardianVersion);
        check("cookies-version", cookiesVersion);
        if (baseUrl == null || !baseUrl.matches("^https?://[^/\\s]+$")) {
            throw new IllegalArgumentException("kursbul.legal.base-url must be an http(s) address without a path or a trailing slash");
        }
    }

    private static void check(String name, String value) {
        if (value == null || !VERSION.matcher(value).matches()) {
            throw new IllegalArgumentException("kursbul.legal." + name + " must match ^[A-Za-z0-9._-]{1,20}$");
        }
    }
}
