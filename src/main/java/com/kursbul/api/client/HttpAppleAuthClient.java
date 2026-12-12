package com.kursbul.api.client;

import com.kursbul.api.util.auth.AppleClientSecretFactory;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/** Real Apple calls with {@link RestClient} and short timeouts. Never used in tests (a fake replaces it). */
@Component
public class HttpAppleAuthClient implements AppleAuthClient {

    static final String TOKEN_URL = "https://appleid.apple.com/auth/token";
    static final String REVOKE_URL = "https://appleid.apple.com/auth/revoke";

    private static final Logger log = LoggerFactory.getLogger(HttpAppleAuthClient.class);

    private final AppleClientSecretFactory secrets;
    private final RestClient rest;

    @Autowired
    public HttpAppleAuthClient(AppleClientSecretFactory secrets) {
        this(secrets, defaultClient());
    }

    HttpAppleAuthClient(AppleClientSecretFactory secrets, RestClient rest) {
        this.secrets = secrets;
        this.rest = rest;
        if (!secrets.isConfigured()) {
            log.warn("Apple key is not configured (APPLE_TEAM_ID, APPLE_KEY_ID, APPLE_PRIVATE_KEY): "
                    + "Apple token exchange and revocation are skipped.");
        }
    }

    private static RestClient defaultClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public boolean isConfigured() {
        return secrets.isConfigured();
    }

    @Override
    public Optional<String> exchangeCode(String clientId, String authorizationCode, String redirectUri) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", secrets.create(clientId));
        form.add("code", authorizationCode);
        form.add("grant_type", "authorization_code");
        if (redirectUri != null && !redirectUri.isBlank()) {
            form.add("redirect_uri", redirectUri);
        }
        Map<String, Object> body = rest.post().uri(TOKEN_URL).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                .retrieve().body(new ParameterizedTypeReference<Map<String, Object>>() { });
        Object token = body == null ? null : body.get("refresh_token");
        return token instanceof String s && !s.isBlank() ? Optional.of(s) : Optional.empty();
    }

    @Override
    public void revokeRefreshToken(String clientId, String refreshToken) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", clientId);
        form.add("client_secret", secrets.create(clientId));
        form.add("token", refreshToken);
        form.add("token_type_hint", "refresh_token");
        rest.post().uri(REVOKE_URL).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().toBodilessEntity();
    }
}
