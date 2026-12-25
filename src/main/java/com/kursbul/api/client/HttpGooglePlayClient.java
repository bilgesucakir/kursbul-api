package com.kursbul.api.client;

import com.kursbul.api.config.StoreProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The Google Play Developer API v3 with the service account {@code kursbul-play} (scope androidpublisher). The OAuth token is made
 * from the key with a signed JWT, like {@link FcmPushSender}. Purchase tokens and the key are never logged.
 */
@Component
public class HttpGooglePlayClient implements GooglePlayClient {

    static final String SCOPE = "https://www.googleapis.com/auth/androidpublisher";
    private static final String BASE = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/";
    private static final String STATE_PREFIX = "SUBSCRIPTION_STATE_";
    private static final Logger log = LoggerFactory.getLogger(HttpGooglePlayClient.class);

    private final RestClient rest;
    private final Clock clock;
    private final String packageName;
    private final Credentials credentials;
    private String accessToken;
    private Instant accessTokenUntil = Instant.EPOCH;

    record Credentials(String clientEmail, PrivateKey privateKey, String tokenUri) { }

    @Autowired
    public HttpGooglePlayClient(StoreProperties props, JsonMapper json, Clock clock) {
        this(props, json, clock, defaultClient());
    }

    HttpGooglePlayClient(StoreProperties props, JsonMapper json, Clock clock, RestClient rest) {
        this.rest = rest;
        this.clock = clock;
        this.packageName = props.google().packageName();
        String key = props.google().serviceAccountJson();
        this.credentials = key.isEmpty() ? null : read(json, key);
    }

    private static RestClient defaultClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(8));
        return RestClient.builder().requestFactory(factory).build();
    }

    /** A broken key is logged (never its content) and Google purchases stay off, so a typo on Render does not stop the API. */
    static Credentials read(JsonMapper json, String text) {
        try {
            JsonNode n = json.readTree(text);
            String pem = n.path("private_key").asString("")
                    .replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
            PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            String email = n.path("client_email").asString("");
            if (email.isBlank()) {
                throw new IllegalArgumentException("client_email missing");
            }
            return new Credentials(email, key, n.path("token_uri").asString("https://oauth2.googleapis.com/token"));
        } catch (RuntimeException | GeneralSecurityException e) {
            log.error("GOOGLE_PLAY_SERVICE_ACCOUNT_JSON could not be read ({}): Google Play purchases are off.", e.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public boolean isConfigured() {
        return credentials != null;
    }

    @Override
    public Optional<PlaySubscription> find(String purchaseToken) {
        try {
            JsonNode body = rest.get().uri(URI.create(BASE + enc(packageName) + "/purchases/subscriptionsv2/tokens/" + enc(purchaseToken)))
                    .header("Authorization", "Bearer " + accessToken()).retrieve().body(JsonNode.class);
            return body == null ? Optional.empty() : parse(body);
        } catch (HttpClientErrorException e) {
            int status = e.getStatusCode().value();
            if (status == 400 || status == 404 || status == 410) {
                return Optional.empty();
            }
            throw unavailable("read", "HTTP " + status);
        } catch (RestClientException | IllegalStateException e) {
            throw unavailable("read", e.getClass().getSimpleName());
        }
    }

    @Override
    public void acknowledge(String productId, String purchaseToken) {
        try {
            rest.post().uri(URI.create(BASE + enc(packageName) + "/purchases/subscriptions/" + enc(productId) + "/tokens/" + enc(purchaseToken) + ":acknowledge"))
                    .header("Authorization", "Bearer " + accessToken()).contentType(MediaType.APPLICATION_JSON).body(Map.of())
                    .retrieve().toBodilessEntity();
        } catch (HttpClientErrorException e) {
            throw unavailable("acknowledge", "HTTP " + e.getStatusCode().value());
        } catch (RestClientException | IllegalStateException e) {
            throw unavailable("acknowledge", e.getClass().getSimpleName());
        }
    }

    /**
     * Google's {@code SubscriptionPurchaseV2}. After a downgrade there are two line items: the running one, and the next plan, which has
     * no {@code expiryTime} until it starts. The one that runs the longest is the plan the kurum has now.
     */
    static Optional<PlaySubscription> parse(JsonNode n) {
        JsonNode line = null;
        Instant expires = null;
        for (JsonNode item : n.path("lineItems")) {
            Instant until = instant(item, "expiryTime");
            if (until != null && (expires == null || until.isAfter(expires))) {
                line = item;
                expires = until;
            }
        }
        String state = n.path("subscriptionState").asString("");
        state = state.startsWith(STATE_PREFIX) ? state.substring(STATE_PREFIX.length()) : state;
        if (line == null && n.path("lineItems").size() > 0) {
            line = n.path("lineItems").get(0); // a pending purchase has no expiry yet
        }
        if (line == null) {
            return Optional.empty();
        }
        JsonNode accounts = n.path("externalAccountIdentifiers");
        return Optional.of(new PlaySubscription(state, text(line, "productId"), instant(n, "startTime"), expires,
                line.path("autoRenewingPlan").path("autoRenewEnabled").asBoolean(false), line.path("offerPhase").has("freeTrial"),
                text(accounts, "obfuscatedExternalAccountId"), text(n, "linkedPurchaseToken"),
                "ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED".equals(n.path("acknowledgementState").asString("")), n.has("testPurchase")));
    }

    private static String text(JsonNode n, String field) {
        String value = n.path(field).asString("");
        return value.isBlank() ? null : value;
    }

    private static Instant instant(JsonNode n, String field) {
        String value = text(n, field);
        try {
            return value == null ? null : Instant.parse(value);
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static GooglePlayUnavailableException unavailable(String what, String why) {
        log.warn("Google Play {} failed ({})", what, why);
        return new GooglePlayUnavailableException(why);
    }

    private synchronized String accessToken() {
        if (credentials == null) {
            throw new IllegalStateException("not configured");
        }
        Instant now = clock.instant();
        if (accessToken != null && now.isBefore(accessTokenUntil)) {
            return accessToken;
        }
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(credentials.clientEmail()).audience(credentials.tokenUri())
                    .claim("scope", SCOPE).issueTime(Date.from(now)).expirationTime(Date.from(now.plusSeconds(3600))).build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(credentials.privateKey()));
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", "urn:ietf:params:oauth:grant-type:jwt-bearer");
            form.add("assertion", jwt.serialize());
            JsonNode body;
            try {
                body = rest.post().uri(credentials.tokenUri()).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form).retrieve().body(JsonNode.class);
            } catch (HttpClientErrorException e) {
                // A refused key must not look like an unknown purchase token (400).
                throw new IllegalStateException("token refused", e);
            }
            if (body == null || body.path("access_token").asString("").isBlank()) {
                throw new IllegalStateException("no access token");
            }
            accessToken = body.path("access_token").asString();
            accessTokenUntil = now.plusSeconds(Math.max(60, body.path("expires_in").asLong(3600) - 120));
            return accessToken;
        } catch (JOSEException e) {
            throw new IllegalStateException("could not sign", e);
        }
    }
}
