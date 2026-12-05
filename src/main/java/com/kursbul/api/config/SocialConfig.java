package com.kursbul.api.config;

import com.kursbul.api.client.AppleTokenVerifier;
import com.kursbul.api.client.GoogleTokenVerifier;
import com.kursbul.api.client.SocialJwtDecoders;
import com.kursbul.api.util.auth.AppleClientSecretFactory;
import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/** Production wiring: the provider key sets (JWKS) are fetched with short timeouts and cached by Nimbus. */
@Configuration
public class SocialConfig {

    @Bean
    public SocialJwtDecoders socialJwtDecoders() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(3));
        factory.setReadTimeout(Duration.ofSeconds(5));
        RestTemplate rest = new RestTemplate(factory);
        return new SocialJwtDecoders(
                NimbusJwtDecoder.withJwkSetUri(GoogleTokenVerifier.JWKS_URI).jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(rest).build(),
                NimbusJwtDecoder.withJwkSetUri(AppleTokenVerifier.JWKS_URI).jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(rest).build());
    }

    /** Fails the startup when the Apple key settings are set but wrong. */
    @Bean
    public AppleClientSecretFactory appleClientSecretFactory(SocialProperties props, Clock clock) {
        return AppleClientSecretFactory.create(props, clock);
    }
}
