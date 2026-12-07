package com.kursbul.api.config;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import javax.crypto.SecretKey;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Our own access tokens: HS256 only. The decoder accepts nothing else (so "alg: none" tokens are rejected). */
@Configuration
public class JwtConfig {

    public static final String ISSUER = "kursbul-api";
    /** Claim that says what a token of ours is for. Access tokens and signup tokens share the key, so this keeps them apart. */
    public static final String CLAIM_USE = "use";
    public static final String USE_ACCESS = "access";
    /** Claim of an access token: the id of the session (refresh token family) it was issued for. Missing on tokens issued before V19. */
    public static final String CLAIM_SESSION = "sid";
    public static final String USE_SOCIAL_SIGNUP = "social_signup";
    /** The challenge token of an admin sign-in that waits for the second factor (docs 13, 23). Never accepted as an access token. */
    public static final String USE_TWO_FACTOR = "two_factor";

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(jwtSigningKey));
    }

    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSigningKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSigningKey).macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> validator = new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(ISSUER));
        decoder.setJwtValidator(validator);
        return decoder;
    }
}
