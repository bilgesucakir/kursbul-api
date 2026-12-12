package com.kursbul.api.auth.social;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.kursbul.api.service.auth.support.AppleHandoffStore;
import com.kursbul.api.support.SocialTestBase;
import com.kursbul.api.support.SocialTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/** The handoff shares the social sign-in limit per IP (3 here), and a turned-away request must not use up the one-time code. */
@TestPropertySource(properties = "kursbul.rate-limit.login-per-ip=3")
class AppleAndroidRateLimitTest extends SocialTestBase {

    @Autowired
    AppleHandoffStore handoffs;

    @Test
    void aRateLimitedHandoffRequestDoesNotUseUpTheCode() throws Exception {
        MvcResult cb = mvc.perform(post("/api/v1/auth/apple/android-callback").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("id_token", SocialTokens.apple(sub(), uniqueEmail(), "n-rl").aud("com.example.web").sign())
                .param("code", "c").param("state", "state-12345678")).andReturn();
        String location = cb.getResponse().getHeader("Location");
        String code = location.substring(location.indexOf("handoff=") + 8, location.indexOf("&state="));
        int before = handoffs.size();
        for (int i = 0; i < 3; i++) {
            assertThat(handoffRequest("B".repeat(43), "x").getResponse().getStatus()).isEqualTo(401);
        }
        MvcResult limited = handoffRequest(code, "n-rl");
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(handoffs.size()).isEqualTo(before);
    }

    private MvcResult handoffRequest(String handoff, String rawNonce) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/apple/handoff", json("handoff", handoff, "rawNonce", rawNonce))).andReturn();
    }
}
