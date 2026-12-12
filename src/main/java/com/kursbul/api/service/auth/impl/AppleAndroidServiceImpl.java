package com.kursbul.api.service.auth.impl;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.kursbul.api.config.AppleAndroidProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.auth.AppleAndroidService;
import com.kursbul.api.service.auth.support.AppleHandoffStore;
import com.kursbul.api.util.Text;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

/** See {@link AppleAndroidService}. Nothing here is logged: tokens, codes, names and emails never reach a log. */
@Service
public class AppleAndroidServiceImpl implements AppleAndroidService {

    private static final Pattern STATE = Pattern.compile("^[A-Za-z0-9._~-]{8,200}$");
    static final int MAX_ID_TOKEN = 4096;
    static final int MAX_CODE = 2048;
    static final int MAX_USER_JSON = 4096;
    private static final int MAX_NAME = 100;

    private final AppleHandoffStore handoffs;
    private final AppleAndroidProperties props;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;
    private final JsonMapper json;

    public AppleAndroidServiceImpl(AppleHandoffStore handoffs, AppleAndroidProperties props, RateLimiter rateLimiter,
                                   RateLimitProperties limits, JsonMapper json) {
        this.handoffs = handoffs;
        this.props = props;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
        this.json = json;
    }

    @Override
    public String handleCallback(String state, String error, String idToken, String code, String user, String ip) {
        rateLimiter.check("apple-android-callback-ip", ip, limits.appleCallbackPerIp(), limits.appleCallbackWindow());
        if (state == null || !STATE.matcher(state).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATE", "The sign-in request is not valid.");
        }
        if (error != null && !error.isBlank()) {
            return redirect(state, "error", "user_cancelled_authorize".equals(error.trim()) ? "cancelled" : "failed");
        }
        if (idToken == null || idToken.isBlank() || idToken.length() > MAX_ID_TOKEN) {
            return redirect(state, "error", "failed");
        }
        String authorizationCode = code == null || code.isBlank() || code.length() > MAX_CODE ? null : code.trim();
        String[] names = names(user);
        String handoff = handoffs.put(new AppleHandoffStore.Handoff(idToken.trim(), authorizationCode, names[0], names[1]));
        return redirect(state, "handoff", handoff);
    }

    private String redirect(String state, String key, String value) {
        // Every value is URL safe (Base64url, the state pattern, fixed words), the builder still encodes defensively.
        return UriComponentsBuilder.fromUriString(props.androidReturnUrl()).queryParam(key, value).queryParam("state", state)
                .build().encode().toUriString();
    }

    /** {"name":{"firstName","lastName"},"email"}: only the names are read, leniently (bad JSON means no names). */
    private String[] names(String user) {
        String[] out = new String[2];
        if (user == null || user.isBlank() || user.length() > MAX_USER_JSON) {
            return out;
        }
        try {
            JsonNode name = json.readTree(user).path("name");
            out[0] = cleanName(name.path("firstName"));
            out[1] = cleanName(name.path("lastName"));
        } catch (Exception e) {
            // Not JSON: the person types the name on the sign-up form.
        }
        return out;
    }

    private static String cleanName(JsonNode node) {
        if (!node.isTextual()) {
            return null;
        }
        String trimmed = Text.trimToNull(node.asText());
        return trimmed == null || trimmed.length() > MAX_NAME ? null : trimmed;
    }
}
