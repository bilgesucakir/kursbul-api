package com.kursbul.api.service.auth.support;

import com.kursbul.api.config.AppleAndroidProperties;
import com.kursbul.api.util.TokenHasher;
import com.kursbul.api.util.TtlCache;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Parks what Apple posted to the Android callback until the app collects it (docs/13-auth.md "Apple sign-in on Android").
 * In memory on purpose: the API runs as one instance (like the rate limiter), a restart only makes the person sign in
 * again. A handoff code is 32 random bytes (Base64url), valid for 3 minutes, taken exactly once; only its HMAC hash is
 * used as the key, so a heap dump does not list usable codes. The number of entries is capped, the oldest goes first.
 */
@Component
public class AppleHandoffStore {

    private static final String PURPOSE = "apple-android-handoff";

    /** What the callback kept. Never printed (identity token, authorization code and names are sensitive). */
    public record Handoff(String idToken, String code, String firstName, String lastName) {
        @Override
        public String toString() {
            return "Handoff[hidden]";
        }
    }

    private final TtlCache<String, Handoff> cache;
    private final TokenHasher hasher;
    private final SecureRandom random = new SecureRandom();

    public AppleHandoffStore(TokenHasher hasher, Clock clock, AppleAndroidProperties props) {
        this.hasher = hasher;
        this.cache = new TtlCache<>(props.maxHandoffs(), props.handoffTtl(), clock);
    }

    /** @return the new handoff code, to give to the browser (once) */
    public String put(Handoff handoff) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        cache.put(hasher.hash(PURPOSE, code), handoff);
        return code;
    }

    /** Removes and returns the entry; empty when the code is unknown, expired or already used. */
    public Optional<Handoff> take(String code) {
        return cache.take(hasher.hash(PURPOSE, code));
    }

    /** Number of parked handoffs (for tests). */
    public int size() {
        return cache.size();
    }
}
