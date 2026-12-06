package com.kursbul.api.support;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** Base for the auth integration tests: real Spring Security chain, real PostGIS container, emails captured in memory. */
@Import(AuthTestBase.TestMail.class)
public abstract class AuthTestBase extends PostgisTestBase {

    public static final String PASSWORD = "Sup3rSecret99";

    @TestConfiguration
    static class TestMail {
        @Bean
        @Primary
        CapturingEmailSender capturingEmailSender() {
            return new CapturingEmailSender();
        }

        // Cloudflare R2 is never called from tests: pictures go to memory.
        @Bean
        @Primary
        InMemoryImageStorage inMemoryImageStorage() {
            return new InMemoryImageStorage();
        }

        // OpenStreetMap is never called from tests: the stubs replace the real clients.
        @Bean
        @Primary
        FakeGeocodingClient fakeGeocodingClient() {
            return new FakeGeocodingClient();
        }

        @Bean
        @Primary
        FakeTransitLookupClient fakeTransitLookupClient() {
            return new FakeTransitLookupClient();
        }
    }

    @Autowired
    protected WebApplicationContext context;
    @Autowired
    protected CapturingEmailSender mail;
    @Autowired
    protected JdbcTemplate jdbc;

    protected MockMvc mvc;

    @BeforeEach
    void setUpMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    protected static String uniqueEmail() {
        return "user-" + UUID.randomUUID() + "@example.test";
    }

    protected static String json(String... kv) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < kv.length; i += 2) {
            if (i > 0) {
                sb.append(',');
            }
            String v = kv[i + 1];
            sb.append('"').append(kv[i]).append("\":").append(v == null ? "null" : v.startsWith("@") ? v.substring(1) : '"' + v + '"');
        }
        return sb.append('}').toString();
    }

    protected static String registerBody(String email, String password) {
        return json("email", email, "password", password, "firstName", "Test", "lastName", "Person",
                "birthDate", "1990-05-17", "accountType", "USER",
                "acceptedTermsVersion", "2026-12-01", "acceptedPrivacyVersion", "2026-12-01");
    }

    protected MockHttpServletRequestBuilder postJson(String url, String body) {
        return post(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected MockHttpServletRequestBuilder authed(MockHttpServletRequestBuilder b, String accessToken) {
        return b.header("Authorization", "Bearer " + accessToken);
    }

    protected void register(String email, String password) throws Exception {
        mvc.perform(postJson("/api/v1/auth/register", registerBody(email, password)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isAccepted());
    }

    protected MvcResult login(String email, String password) throws Exception {
        return mvc.perform(postJson("/api/v1/auth/login", json("email", email, "password", password))).andReturn();
    }

    /** Registers, logs in and returns the login body. The account is NOT verified. */
    protected String registerAndLogin(String email) throws Exception {
        register(email, PASSWORD);
        MvcResult r = login(email, PASSWORD);
        org.junit.jupiter.api.Assertions.assertEquals(200, r.getResponse().getStatus());
        return r.getResponse().getContentAsString();
    }

    /** Registers, verifies the email with the captured code, logs in and returns the login body. */
    protected String registerVerifyAndLogin(String email) throws Exception {
        String body = registerAndLogin(email);
        String accountId = read(body, "$.accountId");
        String code = mail.lastCode(email, OneTimeCodePurpose.VERIFY_EMAIL).orElseThrow();
        mvc.perform(authed(postJson("/api/v1/accounts/" + accountId + "/email-verification/confirm", json("code", code)), read(body, "$.accessToken")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isNoContent());
        MvcResult r = login(email, PASSWORD);
        return r.getResponse().getContentAsString();
    }

    protected static String read(String json, String path) {
        Object v = JsonPath.read(json, path);
        return String.valueOf(v);
    }

    protected static MockHttpServletRequestBuilder getReq(String url) {
        return get(url);
    }

    protected static MockHttpServletRequestBuilder deleteJson(String url, String body) {
        return delete(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    protected static MockHttpServletRequestBuilder putJson(String url, String body) {
        return put(url).contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
