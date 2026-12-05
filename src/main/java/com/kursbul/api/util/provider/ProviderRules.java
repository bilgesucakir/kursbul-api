package com.kursbul.api.util.provider;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.Text;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * Input rules for provider data that bean validation cannot express: Turkish phone numbers (normalised to E.164)
 * and user-supplied URLs. URLs are only checked and stored: the server never fetches them (SSRF, attack list 11).
 */
public final class ProviderRules {

    /** Keys allowed in {@code socialLinks}; {@code other} is for any other link (blog, WhatsApp channel ...). */
    public static final Set<String> SOCIAL_KEYS = Set.of("instagram", "facebook", "x", "youtube", "tiktok", "linkedin", "other");

    private static final Pattern PHONE_CHARS = Pattern.compile("^[+]?[0-9 ()\\-.]{7,25}$");
    private static final Pattern NATIONAL_NUMBER = Pattern.compile("^[2-58][0-9]{9}$");

    private ProviderRules() {
    }

    /** Turkish number in any usual notation to {@code +90XXXXXXXXXX}; null for blank input; 400 INVALID_PHONE otherwise. */
    public static String normalizePhone(String raw) {
        String s = Text.trimToNull(raw);
        if (s == null) {
            return null;
        }
        if (!PHONE_CHARS.matcher(s).matches()) {
            throw invalidPhone();
        }
        boolean plus = s.startsWith("+");
        String d = s.replaceAll("[^0-9]", "");
        if (d.startsWith("0090")) {
            d = d.substring(4);
        } else if ((plus || d.length() == 12) && d.startsWith("90")) {
            d = d.substring(2);
        } else if (plus) {
            throw invalidPhone(); // a foreign number
        } else if (d.length() == 11 && d.startsWith("0")) {
            d = d.substring(1);
        }
        if (!NATIONAL_NUMBER.matcher(d).matches()) {
            throw invalidPhone();
        }
        return "+90" + d;
    }

    /** An absolute http(s) URL with a host and no credentials; null for blank input; 400 INVALID_URL otherwise. */
    public static String httpUrl(String raw, int maxLength) {
        String s = Text.trimToNull(raw);
        if (s == null) {
            return null;
        }
        if (s.length() > maxLength || s.chars().anyMatch(c -> c <= 0x20 || c == 0x7f || c > 0x7e)) {
            throw invalidUrl();
        }
        try {
            URI uri = new URI(s);
            String scheme = uri.getScheme();
            boolean httpScheme = scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
            if (!httpScheme || uri.getHost() == null || uri.getHost().isEmpty() || uri.getUserInfo() != null) {
                throw invalidUrl();
            }
        } catch (URISyntaxException e) {
            throw invalidUrl();
        }
        return s;
    }

    /** Known keys only (lower-cased), every value a valid http(s) URL. Null or empty gives null. */
    public static Map<String, Object> socialLinks(Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        Map<String, Object> out = new TreeMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim().toLowerCase(Locale.ROOT);
            if (!SOCIAL_KEYS.contains(key)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_SOCIAL_LINK_KEY",
                        "Social link keys can be: instagram, facebook, x, youtube, tiktok, linkedin, other.");
            }
            String url = httpUrl(e.getValue(), 300);
            if (url != null) {
                out.put(key, url);
            }
        }
        return out.isEmpty() ? null : out;
    }

    private static ApiException invalidPhone() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE", "Enter a Turkish phone number, for example 0532 123 45 67.");
    }

    private static ApiException invalidUrl() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_URL", "Links must be absolute http:// or https:// addresses.");
    }
}
