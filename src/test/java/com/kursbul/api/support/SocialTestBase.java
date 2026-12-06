package com.kursbul.api.support;

import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.client.SocialJwtDecoders;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Base for the Google / Apple tests: provider tokens are checked against a test RSA key (no JWKS download), the two Apple
 * calls go to {@link FakeAppleAuthClient}, and the client ids are the test ones.
 */
@Import({AuthTestBase.TestMail.class, SocialTestBase.SocialTestConfig.class})
@TestPropertySource(properties = {
        "kursbul.social.google-client-ids=test-google-client,other-google-client",
        "kursbul.social.apple-client-ids=com.example.app,com.example.web"})
public abstract class SocialTestBase extends AuthTestBase {

    @TestConfiguration
    static class SocialTestConfig {
        @Bean
        @Primary
        SocialJwtDecoders testSocialDecoders() {
            NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(SocialTokens.publicKey()).build();
            return new SocialJwtDecoders(decoder, decoder);
        }

        @Bean
        @Primary
        FakeAppleAuthClient fakeAppleAuthClient() {
            return new FakeAppleAuthClient();
        }
    }

    @Autowired
    protected FakeAppleAuthClient appleClient;

    @BeforeEach
    void resetFakes() {
        appleClient.reset();
    }

    protected static String sub() {
        return "sub-" + UUID.randomUUID();
    }

    protected MvcResult google(String idToken) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/google", json("idToken", idToken))).andReturn();
    }

    protected MvcResult apple(String identityToken, String rawNonce, String... extra) throws Exception {
        String[] kv = new String[4 + extra.length];
        kv[0] = "identityToken";
        kv[1] = identityToken;
        kv[2] = "rawNonce";
        kv[3] = rawNonce;
        System.arraycopy(extra, 0, kv, 4, extra.length);
        return mvc.perform(postJson("/api/v1/auth/apple", json(kv))).andReturn();
    }

    protected String completeBody(String signupToken, String birthDate) {
        return json("signupToken", signupToken, "birthDate", birthDate, "accountType", "USER",
                "acceptedTermsVersion", "2026-12-01", "acceptedPrivacyVersion", "2026-12-01", "firstName", "Ayşe", "lastName", "Demir");
    }

    /** Completes a sign-up (adult) and returns the SESSION body. */
    protected String complete(String signupToken) throws Exception {
        MvcResult r = mvc.perform(postJson("/api/v1/auth/social/complete", completeBody(signupToken, "1990-05-17")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.result").value("SESSION")).andReturn();
        return r.getResponse().getContentAsString();
    }

    /** Google sign-up from scratch; returns the SESSION body of the new account. */
    protected String googleSignUp(String sub, String email) throws Exception {
        MvcResult r = google(SocialTokens.google(sub, email).sign());
        org.junit.jupiter.api.Assertions.assertEquals(200, r.getResponse().getStatus());
        return complete(read(r.getResponse().getContentAsString(), "$.signupToken"));
    }

    /** Apple sign-up from scratch; returns the SESSION body. */
    protected String appleSignUp(String sub, String email, String nonce, String code) throws Exception {
        MvcResult r = code == null
                ? apple(SocialTokens.apple(sub, email, nonce).sign(), nonce)
                : apple(SocialTokens.apple(sub, email, nonce).sign(), nonce, "authorizationCode", code);
        org.junit.jupiter.api.Assertions.assertEquals(200, r.getResponse().getStatus());
        return complete(read(r.getResponse().getContentAsString(), "$.signupToken"));
    }
}
