package com.kursbul.api.service.auth.impl;

import com.kursbul.api.config.JwtConfig;
import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.entity.account.enums.AuthMethod;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.auth.SignupTokenService;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * The signup token: our own JWT (HS256, 10 minutes) that carries a verified Google / Apple identity from
 * "SIGNUP_REQUIRED" to "complete". Claims: {@code use = social_signup}, method, sub (provider subject), email, and the
 * Apple refresh token encrypted with FieldEncryptor (only when Apple gave one). It can never be used as an access token
 * (the access path demands {@code use = access}), and an access token can never be used here.
 */
@Service
public class SignupTokenServiceImpl implements SignupTokenService {

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final SocialProperties props;
    private final Clock clock;

    public SignupTokenServiceImpl(JwtEncoder encoder, JwtDecoder decoder, SocialProperties props, Clock clock) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.props = props;
        this.clock = clock;
    }

    @Override
    public String issue(AuthMethod method, String subject, String email, String refreshTokenEnc) {
        Instant now = clock.instant();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .issuedAt(now)
                .expiresAt(now.plus(props.signupTokenTtl()))
                .id(UUID.randomUUID().toString())
                .claim(JwtConfig.CLAIM_USE, JwtConfig.USE_SOCIAL_SIGNUP)
                .claim("method", method.name())
                .claim("provider_sub", subject)
                .claim("email", email);
        if (refreshTokenEnc != null) {
            claims.claim("apple_rt_enc", refreshTokenEnc);
        }
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
    }

    /** @throws ApiException 401 INVALID_SIGNUP_TOKEN for anything that is not a valid, unexpired signup token */
    @Override
    public Claims parse(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!JwtConfig.USE_SOCIAL_SIGNUP.equals(jwt.getClaim(JwtConfig.CLAIM_USE))) {
                throw invalid();
            }
            AuthMethod method = AuthMethod.valueOf(jwt.getClaimAsString("method"));
            String subject = jwt.getClaimAsString("provider_sub");
            String email = jwt.getClaimAsString("email");
            if (method == AuthMethod.EMAIL_PASSWORD || subject == null || subject.isBlank() || email == null || email.isBlank()) {
                throw invalid();
            }
            return new Claims(method, subject, email, jwt.getClaimAsString("apple_rt_enc"));
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    private static ApiException invalid() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "INVALID_SIGNUP_TOKEN", "The sign-up token is not valid or has expired. Please sign in again.");
    }
}
