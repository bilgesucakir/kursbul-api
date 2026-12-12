package com.kursbul.api.auth.social;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.kursbul.api.service.auth.support.AppleHandoffStore;
import com.kursbul.api.support.SocialTestBase;
import com.kursbul.api.support.SocialTokens;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

/** Apple sign-in for Android (docs/13-auth.md): the form-post callback, the in-memory handoff and the shared sign-in path. */
class AppleAndroidTest extends SocialTestBase {

    private static final String CALLBACK = "/api/v1/auth/apple/android-callback";
    private static final String RETURN_PAGE = "https://kursbul.app/auth/apple/android";
    private static final String CALLBACK_URL = "https://api.kursbul.app/api/v1/auth/apple/android-callback";
    private static final String WEB = "com.example.web";
    private static final String STATE = "state-1234.abc_~";

    /** A clock the test can move: only this test class's context has it. */
    static final AtomicLong SKEW_SECONDS = new AtomicLong();

    @TestConfiguration
    static class MovableClock {
        @Bean
        @Primary
        Clock movableClock() {
            return new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneOffset.UTC;
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return this;
                }

                @Override
                public Instant instant() {
                    return Instant.now().plusSeconds(SKEW_SECONDS.get());
                }
            };
        }
    }

    @Autowired
    AppleHandoffStore handoffs;

    private static String uniqueState() {
        return "st-" + java.util.UUID.randomUUID();
    }

    private MockHttpServletRequestBuilder form(String... kv) {
        MockHttpServletRequestBuilder b = post(CALLBACK).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header("Origin", "https://appleid.apple.com");
        for (int i = 0; i < kv.length; i += 2) {
            b.param(kv[i], kv[i + 1]);
        }
        return b;
    }

    private static String location(MvcResult r) {
        return r.getResponse().getHeader("Location");
    }

    private static String query(MvcResult r, String name) {
        return UriComponentsBuilder.fromUri(URI.create(location(r))).build().getQueryParams().getFirst(name);
    }

    private MvcResult callback(String idToken, String code, String state, String user) throws Exception {
        return user == null ? mvc.perform(form("id_token", idToken, "code", code, "state", state)).andReturn()
                : mvc.perform(form("id_token", idToken, "code", code, "state", state, "user", user)).andReturn();
    }

    private MvcResult handoff(String handoff, String rawNonce) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/apple/handoff", json("handoff", handoff, "rawNonce", rawNonce, "deviceLabel", "Pixel"))).andReturn();
    }

    private static String userJson(String first, String last) {
        return "{\"name\":{\"firstName\":\"" + first + "\",\"lastName\":\"" + last + "\"},\"email\":\"someone@example.test\"}";
    }

    // ---- callback ----

    @Test
    void callbackParksTheResultAndRedirectsWithHandoffAndState() throws Exception {
        int before = handoffs.size();
        String state = uniqueState();
        MvcResult r = callback(SocialTokens.apple(sub(), uniqueEmail(), "n1").aud(WEB).sign(), "code-1", state, userJson("Ayşe", "Demir"));
        assertThat(r.getResponse().getStatus()).isEqualTo(303);
        assertThat(location(r)).startsWith(RETURN_PAGE + "?handoff=");
        assertThat(query(r, "state")).isEqualTo(state);
        assertThat(query(r, "handoff")).matches("^[A-Za-z0-9_-]{43}$");
        assertThat(r.getResponse().getHeader("Cache-Control")).contains("no-store");
        assertThat(r.getResponse().getHeader("Referrer-Policy")).isEqualTo("no-referrer");
        assertThat(handoffs.size()).isEqualTo(before + 1);
        assertThat(r.getResponse().getContentAsString()).isEmpty();
        // It is parked, not verified: a made-up token is parked just the same and fails only at the handoff.
        MvcResult junk = callback("not.a.jwt", "c", uniqueState(), null);
        assertThat(junk.getResponse().getStatus()).isEqualTo(303);
        assertThat(location(junk)).contains("handoff=");
    }

    @Test
    void cancelAndOtherErrorsRedirectWithErrorAndStateAndStoreNothing() throws Exception {
        int before = handoffs.size();
        String state = uniqueState();
        MvcResult cancelled = mvc.perform(form("error", "user_cancelled_authorize", "state", state)).andReturn();
        assertThat(cancelled.getResponse().getStatus()).isEqualTo(303);
        assertThat(location(cancelled)).isEqualTo(RETURN_PAGE + "?error=cancelled&state=" + state);

        MvcResult failed = mvc.perform(form("error", "invalid_client", "state", state)).andReturn();
        assertThat(failed.getResponse().getStatus()).isEqualTo(303);
        assertThat(location(failed)).isEqualTo(RETURN_PAGE + "?error=failed&state=" + state);

        // No error and no token: also a failure.
        MvcResult empty = mvc.perform(form("state", state)).andReturn();
        assertThat(location(empty)).isEqualTo(RETURN_PAGE + "?error=failed&state=" + state);
        assertThat(handoffs.size()).isEqualTo(before);
        assertThat(cancelled.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void badStateIsPlain400WithoutRedirect() throws Exception {
        String token = SocialTokens.apple(sub(), uniqueEmail(), "n1").aud(WEB).sign();
        int before = handoffs.size();
        for (String bad : new String[] {null, "", "short", "has space in it", "bad<script>chars", "a".repeat(201), "https://evil.example/x"}) {
            MockHttpServletRequestBuilder b = bad == null ? form("id_token", token, "code", "c") : form("id_token", token, "code", "c", "state", bad);
            MvcResult r = mvc.perform(b).andReturn();
            assertThat(r.getResponse().getStatus()).as("state=%s", bad).isEqualTo(400);
            assertThat(r.getResponse().getHeader("Location")).isNull();
            assertThat(r.getResponse().getContentType()).startsWith("text/plain");
            assertThat(r.getResponse().getContentAsString()).doesNotContain("evil");
        }
        // 8 and 200 characters are fine.
        assertThat(mvc.perform(form("error", "x", "state", "12345678")).andReturn().getResponse().getStatus()).isEqualTo(303);
        assertThat(mvc.perform(form("error", "x", "state", "a".repeat(200))).andReturn().getResponse().getStatus()).isEqualTo(303);
        assertThat(handoffs.size()).isEqualTo(before);
    }

    @Test
    void callbackIsRateLimitedPerIpWithPlainText() throws Exception {
        for (int i = 1; i <= 30; i++) {
            assertThat(mvc.perform(form("error", "x", "state", uniqueState()).with(ip("10.99.0.1"))).andReturn().getResponse().getStatus()).isEqualTo(303);
        }
        MvcResult limited = mvc.perform(form("error", "x", "state", uniqueState()).with(ip("10.99.0.1"))).andReturn();
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(limited.getResponse().getContentType()).startsWith("text/plain");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
        assertThat(limited.getResponse().getHeader("Location")).isNull();
        // Another address is not affected.
        assertThat(mvc.perform(form("error", "x", "state", uniqueState()).with(ip("10.99.0.2"))).andReturn().getResponse().getStatus()).isEqualTo(303);
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor ip(String addr) {
        return request -> {
            request.setRemoteAddr(addr);
            return request;
        };
    }

    @Test
    void aBodyOverSixteenKilobytesIsRefused() throws Exception {
        String big = "x".repeat(17 * 1024);
        MvcResult r = mvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content(("state=" + uniqueState() + "&id_token=" + big).getBytes(StandardCharsets.UTF_8))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(413);
        assertThat(r.getResponse().getHeader("Location")).isNull();
        // A normal Apple-sized form passes.
        assertThat(callback(SocialTokens.apple(sub(), uniqueEmail(), "n").aud(WEB).sign(), "c", uniqueState(), null).getResponse().getStatus()).isEqualTo(303);
    }

    @Test
    void otherMethodsAndContentTypesAreNotTheCallback() throws Exception {
        assertThat(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(CALLBACK + "?state=" + uniqueState())).andReturn()
                .getResponse().getStatus()).isIn(401, 403, 405);
        assertThat(mvc.perform(post(CALLBACK).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn().getResponse().getStatus()).isEqualTo(415);
    }

    // ---- handoff ----

    @Test
    void newPersonGetsSignupRequiredWithTheNameAndTheCodeIsExchangedWithTheCallbackAddress() throws Exception {
        String sub = sub();
        String email = uniqueEmail();
        appleClient.refreshTokenByCode.put("android-code-1", "refresh-1");
        MvcResult cb = callback(SocialTokens.apple(sub, email, "raw-1").aud(WEB).sign(), "android-code-1", uniqueState(), userJson("  Ayşe ", "Demir"));
        MvcResult h = handoff(query(cb, "handoff"), "raw-1");
        String body = h.getResponse().getContentAsString();
        assertThat(h.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(body, "$.result")).isEqualTo("SIGNUP_REQUIRED");
        assertThat(read(body, "$.email")).isEqualTo(email);
        assertThat(read(body, "$.firstName")).isEqualTo("Ayşe");
        assertThat(read(body, "$.lastName")).isEqualTo("Demir");
        assertThat(appleClient.exchanges).containsExactly(WEB + "|" + CALLBACK_URL);
        // The exchanged refresh token rides in the signup token and is stored once the sign-up is completed.
        String accountId = read(complete(read(body, "$.signupToken")), "$.accountId");
        assertThat(jdbc.queryForObject("select provider_refresh_token_enc is not null from auth_identity where account_id = ?::uuid and method = 'APPLE'",
                Boolean.class, accountId)).isTrue();
    }

    @Test
    void knownPersonGetsASessionAndIosStyleCallsStillSendNoRedirectAddress() throws Exception {
        String sub = sub();
        String email = uniqueEmail();
        String session = appleSignUp(sub, email, "ios-nonce", "ios-code"); // the iOS path, SocialAuthService.signInWithApple
        assertThat(appleClient.exchanges).containsExactly("com.example.app|null");
        appleClient.exchanges.clear();

        // Later sign-in from Android: Apple leaves the email and the name out.
        MvcResult cb = callback(SocialTokens.apple(sub, null, "raw-2").aud(WEB).sign(), "android-code-2", uniqueState(), null);
        MvcResult h = handoff(query(cb, "handoff"), "raw-2");
        String body = h.getResponse().getContentAsString();
        assertThat(h.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(body, "$.result")).isEqualTo("SESSION");
        assertThat(read(body, "$.accountId")).isEqualTo(read(session, "$.accountId"));
        assertThat(appleClient.exchanges).containsExactly(WEB + "|" + CALLBACK_URL);
    }

    @Test
    void handoffWorksOnlyOnce() throws Exception {
        MvcResult cb = callback(SocialTokens.apple(sub(), uniqueEmail(), "raw-3").aud(WEB).sign(), "c", uniqueState(), null);
        String code = query(cb, "handoff");
        assertThat(handoff(code, "raw-3").getResponse().getStatus()).isEqualTo(200);
        assertInvalidHandoff(handoff(code, "raw-3"));
    }

    @Test
    void unknownCodeIs401() throws Exception {
        assertInvalidHandoff(handoff("A".repeat(43), "raw"));
    }

    @Test
    void expiredCodeIs401() throws Exception {
        MvcResult cb = callback(SocialTokens.apple(sub(), uniqueEmail(), "raw-4").aud(WEB).sign(), "c", uniqueState(), null);
        String code = query(cb, "handoff");
        SKEW_SECONDS.set(Duration.ofMinutes(3).plusSeconds(5).toSeconds());
        try {
            assertInvalidHandoff(handoff(code, "raw-4"));
        } finally {
            SKEW_SECONDS.set(0);
        }
        // Still inside the 3 minutes: fine.
        MvcResult cb2 = callback(SocialTokens.apple(sub(), uniqueEmail(), "raw-5").aud(WEB).sign(), "c", uniqueState(), null);
        SKEW_SECONDS.set(Duration.ofMinutes(2).toSeconds());
        try {
            assertThat(handoff(query(cb2, "handoff"), "raw-5").getResponse().getStatus()).isEqualTo(200);
        } finally {
            SKEW_SECONDS.set(0);
        }
    }

    @Test
    void theAppleChecksRunOnTheStoredTokenWithTheGivenNonce() throws Exception {
        // Wrong nonce: the same 401 as POST /auth/apple, and the code is used up.
        MvcResult cb = callback(SocialTokens.apple(sub(), uniqueEmail(), "right-nonce").aud(WEB).sign(), "c", uniqueState(), null);
        String code = query(cb, "handoff");
        MvcResult wrong = handoff(code, "wrong-nonce");
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(wrong.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SOCIAL_TOKEN");
        assertInvalidHandoff(handoff(code, "right-nonce"));

        // Audience not in APPLE_CLIENT_IDS, and a token signed with another key.
        String nonce = "n-aud";
        for (String bad : new String[] {SocialTokens.apple(sub(), uniqueEmail(), nonce).aud("com.other.app").sign(),
                SocialTokens.apple(sub(), uniqueEmail(), nonce).aud(WEB).sign(SocialTokens.OTHER_KEYS), "not.a.jwt"}) {
            MvcResult r = handoff(query(callback(bad, "c", uniqueState(), null), "handoff"), nonce);
            assertThat(r.getResponse().getStatus()).isEqualTo(401);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_SOCIAL_TOKEN");
        }
    }

    @Test
    void badNamesAreDroppedAndBadUserJsonIsIgnored() throws Exception {
        MvcResult longName = callback(SocialTokens.apple(sub(), uniqueEmail(), "n1").aud(WEB).sign(), "c", uniqueState(), userJson("A".repeat(101), "Demir"));
        String body = handoff(query(longName, "handoff"), "n1").getResponse().getContentAsString();
        assertThat(read(body, "$.result")).isEqualTo("SIGNUP_REQUIRED");
        assertThat(body).doesNotContain("AAAA");
        assertThat(read(body, "$.lastName")).isEqualTo("Demir");

        MvcResult broken = callback(SocialTokens.apple(sub(), uniqueEmail(), "n2").aud(WEB).sign(), "c", uniqueState(), "{not json");
        assertThat(broken.getResponse().getStatus()).isEqualTo(303);
        assertThat(location(broken)).contains("handoff=");
    }

    @Test
    void handoffRequestIsValidated() throws Exception {
        assertThat(handoff("", "raw").getResponse().getStatus()).isEqualTo(400);
        assertThat(handoff("bad code!", "raw").getResponse().getStatus()).isEqualTo(400);
        assertThat(handoff("A".repeat(101), "raw").getResponse().getStatus()).isEqualTo(400);
        assertThat(handoff("A".repeat(43), "").getResponse().getStatus()).isEqualTo(400);
        assertThat(mvc.perform(postJson("/api/v1/auth/apple/handoff", json("handoff", "A".repeat(43), "rawNonce", "r", "role", "ADMIN"))).andReturn()
                .getResponse().getStatus()).isEqualTo(400);
    }

    private void assertInvalidHandoff(MvcResult r) throws Exception {
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_APPLE_HANDOFF");
    }
}
