package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.util.auth.AppleClientSecretFactory;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** The real client against a mock server: the request shape only, never Apple. */
class HttpAppleAuthClientTest {

    @Test
    void exchangeAndRevokeSendTheFormFields() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getEncoder().encodeToString(g.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
        AppleClientSecretFactory secrets = AppleClientSecretFactory.create(
                new SocialProperties(List.of(), List.of(), "TEAM", "KEY", pem, null, Duration.ofMinutes(10), Duration.ofSeconds(60)), Clock.systemUTC());

        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpAppleAuthClient client = new HttpAppleAuthClient(secrets, builder.build());

        server.expect(requestTo("https://appleid.apple.com/auth/token")).andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("client_id=com.example.app"),
                        org.hamcrest.Matchers.containsString("code=the-code"),
                        org.hamcrest.Matchers.containsString("grant_type=authorization_code"),
                        org.hamcrest.Matchers.containsString("client_secret="))))
                .andRespond(withSuccess("{\"access_token\":\"a\",\"refresh_token\":\"r-1\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://appleid.apple.com/auth/revoke")).andExpect(method(HttpMethod.POST))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("token=r-1"),
                        org.hamcrest.Matchers.containsString("token_type_hint=refresh_token"))))
                .andRespond(withSuccess());
        assertThat(client.exchangeCode("com.example.app", "the-code")).contains("r-1");
        client.revokeRefreshToken("com.example.app", "r-1");
        server.verify();
    }

    @Test
    void exchangeSendsTheRedirectUriOnlyWhenGiven() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        String pem = "-----BEGIN PRIVATE KEY-----\n" + Base64.getEncoder().encodeToString(g.generateKeyPair().getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----";
        AppleClientSecretFactory secrets = AppleClientSecretFactory.create(
                new SocialProperties(List.of(), List.of(), "TEAM", "KEY", pem, null, Duration.ofMinutes(10), Duration.ofSeconds(60)), Clock.systemUTC());
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HttpAppleAuthClient client = new HttpAppleAuthClient(secrets, builder.build());

        // Without a redirect address (iOS, Apple JS): no redirect_uri field.
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("redirect_uri"))))
                .andRespond(withSuccess("{\"refresh_token\":\"r-1\"}", MediaType.APPLICATION_JSON));
        // Android web flow: the callback address the code was issued for, form encoded.
        server.expect(requestTo("https://appleid.apple.com/auth/token"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "redirect_uri=https%3A%2F%2Fapi.kursbul.app%2Fapi%2Fv1%2Fauth%2Fapple%2Fandroid-callback")))
                .andRespond(withSuccess("{\"refresh_token\":\"r-2\"}", MediaType.APPLICATION_JSON));
        assertThat(client.exchangeCode("com.example.web", "c1")).contains("r-1");
        assertThat(client.exchangeCode("com.example.web", "c2", "https://api.kursbul.app/api/v1/auth/apple/android-callback")).contains("r-2");
        server.verify();
    }
}
