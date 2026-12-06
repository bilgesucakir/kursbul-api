package com.kursbul.api.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * Checks the secrets before the app accepts any traffic. Messages name the setting only, never its value.
 * <ul>
 *   <li>JWT_SECRET and TOKEN_PEPPER: Base64, at least 32 bytes after decoding. ENCRYPTION_KEY: Base64, exactly 32 bytes.</li>
 *   <li>The three must differ from each other.</li>
 *   <li>Known development values are accepted only when the profile {@code local} or {@code test} is active and {@code prod} is not.</li>
 *   <li>On {@code prod}: MAIL_HOST and MAIL_FROM must be set and CORS must not allow "*".</li>
 * </ul>
 */
public final class SecretsValidator {

    /** The development values of application-local.yml / application-test.yml. Never accepted on prod. */
    public static final Set<String> KNOWN_DEV_VALUES = Set.of(
            "ZGV2LW9ubHktand0LXNlY3JldC1OT1QtRk9SLVBST0QtMDAwMQ==",
            "ZGV2LW9ubHktdG9rZW4tcGVwcGVyLU5PVC1GT1ItUFJPRC0wMQ==",
            "ZGV2LW9ubHktZW5jLWtleS0zMi1ieXRlcy1sb25nISE=");

    private static final int MIN_BYTES = 32;

    private SecretsValidator() {
    }

    /** @throws IllegalStateException listing every problem (setting names only) */
    public static void validate(SecurityProperties props, MailProperties mail, String mailHost, boolean prod, boolean devValuesAllowed) {
        List<String> problems = new ArrayList<>();
        byte[] jwt = check("JWT_SECRET", props.jwtSecret(), MIN_BYTES, false, devValuesAllowed, problems);
        byte[] pepper = check("TOKEN_PEPPER", props.tokenPepper(), MIN_BYTES, false, devValuesAllowed, problems);
        byte[] enc = check("ENCRYPTION_KEY", props.encryptionKey(), 32, true, devValuesAllowed, problems);
        if (jwt != null && pepper != null && Arrays.equals(jwt, pepper)) {
            problems.add("JWT_SECRET and TOKEN_PEPPER must be different values");
        }
        if (jwt != null && enc != null && Arrays.equals(jwt, enc)) {
            problems.add("JWT_SECRET and ENCRYPTION_KEY must be different values");
        }
        if (pepper != null && enc != null && Arrays.equals(pepper, enc)) {
            problems.add("TOKEN_PEPPER and ENCRYPTION_KEY must be different values");
        }
        if (prod) {
            if (mailHost == null || mailHost.isBlank()) {
                problems.add("MAIL_HOST is required on prod");
            }
            if (mail.from() == null || mail.from().isBlank()) {
                problems.add("MAIL_FROM is required on prod");
            }
            if (props.corsAllowedOrigins().stream().anyMatch(o -> o.contains("*"))) {
                problems.add("CORS_ALLOWED_ORIGINS must list exact origins on prod (no wildcard)");
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to start, invalid security settings: " + String.join("; ", problems));
        }
    }

    /**
     * The R2 image settings (doc 25). Nothing set is fine (uploads answer 503, or a local folder is used locally). On prod a
     * half-finished setup, or an endpoint / public address that is not https, stops the start. Setting names only in the message.
     *
     * @throws IllegalStateException listing every problem
     */
    public static void validateImages(ImageProperties images, boolean prod) {
        if (!prod || images.missingR2Settings().size() == 5) {
            return;
        }
        List<String> problems = new ArrayList<>();
        if (images.r2PartlyConfigured()) {
            problems.add("the R2 settings are only partly given, missing: " + String.join(", ", images.missingR2Settings()));
        } else {
            if (!images.endpoint().trim().startsWith("https://")) {
                problems.add("R2_ENDPOINT must start with https://");
            }
            if (!images.publicBaseUrl().trim().startsWith("https://")) {
                problems.add("R2_PUBLIC_BASE_URL must start with https://");
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Refusing to start, invalid image settings: " + String.join("; ", problems));
        }
    }

    private static byte[] check(String name, String value, int bytes, boolean exact, boolean devAllowed, List<String> problems) {
        if (value == null || value.isBlank()) {
            problems.add(name + " is missing");
            return null;
        }
        if (!devAllowed && KNOWN_DEV_VALUES.contains(value.trim())) {
            problems.add(name + " is a known development value and must not be used here");
            return null;
        }
        byte[] decoded;
        try {
            decoded = Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException e) {
            problems.add(name + " is not valid Base64");
            return null;
        }
        if (exact ? decoded.length != bytes : decoded.length < bytes) {
            problems.add(name + (exact ? " must be exactly " : " must be at least ") + bytes + " bytes after Base64 decoding");
            return null;
        }
        return decoded;
    }
}
