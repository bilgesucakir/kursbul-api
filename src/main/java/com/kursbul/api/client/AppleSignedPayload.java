package com.kursbul.api.client;

import java.time.Instant;
import java.util.Map;

/** The claims of a verified App Store signed JWS (notification, transaction or renewal info), with small typed readers. */
public record AppleSignedPayload(Map<String, Object> claims) {

    public String string(String key) {
        Object v = claims.get(key);
        return v instanceof String s && !s.isBlank() ? s : null;
    }

    public Long number(String key) {
        Object v = claims.get(key);
        return v instanceof Number n ? n.longValue() : null;
    }

    /** A millisecond timestamp as an instant (Apple sends dates as milliseconds since 1970). */
    public Instant instant(String key) {
        Long ms = number(key);
        return ms == null ? null : Instant.ofEpochMilli(ms);
    }

    @SuppressWarnings("unchecked")
    public AppleSignedPayload object(String key) {
        Object v = claims.get(key);
        return v instanceof Map<?, ?> m ? new AppleSignedPayload((Map<String, Object>) m) : null;
    }
}
