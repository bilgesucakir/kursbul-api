package com.kursbul.api.client;

import com.kursbul.api.config.PushProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Firebase Cloud Messaging HTTP v1 (docs/35-api-push.md). The OAuth token is made from the service account key with a signed JWT
 * (RS256, scope firebase.messaging) and kept until shortly before it expires; no Google library is needed. Never used in tests.
 */
@Component
public class FcmPushSender implements PushSender {

    static final String CLICK_ACTION = "com.kursbul.app.OPEN_NOTIFICATION";
    static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final Logger log = LoggerFactory.getLogger(FcmPushSender.class);

    private final RestClient rest;
    private final Clock clock;
    private final Credentials credentials;
    private String accessToken;
    private Instant accessTokenUntil = Instant.EPOCH;

    record Credentials(String projectId, String clientEmail, PrivateKey privateKey, String tokenUri) { }

    @Autowired
    public FcmPushSender(PushProperties props, JsonMapper json, Clock clock) {
        this(props, json, clock, defaultClient());
    }

    FcmPushSender(PushProperties props, JsonMapper json, Clock clock, RestClient rest) {
        this.rest = rest;
        this.clock = clock;
        this.credentials = props.configured() ? read(json, props.firebaseServiceAccountJson()) : null;
        if (credentials == null) {
            log.warn("FIREBASE_SERVICE_ACCOUNT_JSON is not set: push notifications are not sent (the in-app list works).");
        }
    }

    private static RestClient defaultClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        return RestClient.builder().requestFactory(factory).build();
    }

    /** A broken key is logged (never its content) and push stays off, so a typo on Render does not stop the API. */
    static Credentials read(JsonMapper json, String text) {
        try {
            JsonNode n = json.readTree(text);
            String pem = n.path("private_key").asString("")
                    .replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
            PrivateKey key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem)));
            String tokenUri = n.path("token_uri").asString("https://oauth2.googleapis.com/token");
            String projectId = n.path("project_id").asString("");
            String email = n.path("client_email").asString("");
            if (projectId.isBlank() || email.isBlank()) {
                throw new IllegalArgumentException("project_id or client_email missing");
            }
            return new Credentials(projectId, email, key, tokenUri);
        } catch (RuntimeException | GeneralSecurityException e) {
            log.error("FIREBASE_SERVICE_ACCOUNT_JSON could not be read ({}): push notifications are not sent.", e.getClass().getSimpleName());
            return null;
        }
    }

    @Override
    public boolean isConfigured() {
        return credentials != null;
    }

    @Override
    public Result send(String token, PushMessage m) {
        if (credentials == null) {
            return Result.NOT_CONFIGURED;
        }
        Map<String, Object> message = message(token, m);
        try {
            rest.post().uri("https://fcm.googleapis.com/v1/projects/" + credentials.projectId() + "/messages:send")
                    .header("Authorization", "Bearer " + accessToken())
                    .contentType(MediaType.APPLICATION_JSON).body(Map.of("message", message))
                    .retrieve().toBodilessEntity();
            return Result.SENT;
        } catch (org.springframework.web.client.HttpClientErrorException e) {
            return gone(e.getStatusCode(), e.getResponseBodyAsString()) ? Result.GONE : failed(e.getStatusCode().value());
        } catch (RestClientException | IllegalStateException e) {
            log.warn("push could not be sent ({})", e.getClass().getSimpleName());
            return Result.FAILED;
        }
    }

    /** The FCM v1 `message` (docs/35-api-push.md). */
    static Map<String, Object> message(String token, PushMessage m) {
        Map<String, Object> notification = new LinkedHashMap<>();
        notification.put("title", m.title());
        if (m.body() != null && !m.body().isBlank()) {
            notification.put("body", m.body());
        }
        Map<String, Object> androidNotification = new LinkedHashMap<>();
        androidNotification.put("channel_id", m.channel());
        // A tap opens the app through this action, also when it is already running (the app has an intent filter for it).
        androidNotification.put("click_action", CLICK_ACTION);
        if (m.tag() != null) {
            androidNotification.put("tag", m.tag());
        }
        Map<String, Object> message = new LinkedHashMap<>();
        // The apps register Firebase Installation IDs (firebase-messaging 25.1+); "fid" replaces the deprecated "token" field.
        message.put("fid", token);
        message.put("notification", notification);
        message.put("data", m.data());
        message.put("android", Map.of("priority", "HIGH", "notification", androidNotification));
        return message;
    }

    /** 404 UNREGISTERED, or 400 INVALID_ARGUMENT naming the token: the token will never work again. */
    static boolean gone(HttpStatusCode status, String body) {
        String b = body == null ? "" : body;
        return status.value() == 404 || b.contains("UNREGISTERED") || (status.value() == 400 && b.contains("registration token"));
    }

    private static Result failed(int status) {
        log.warn("push was refused by FCM (HTTP {})", status);
        return Result.FAILED;
    }

    private synchronized String accessToken() {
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
            JsonNode body = rest.post().uri(credentials.tokenUri()).contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(JsonNode.class);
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
