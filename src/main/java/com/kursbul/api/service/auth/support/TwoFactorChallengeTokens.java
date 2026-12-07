package com.kursbul.api.service.auth.support;

import com.kursbul.api.config.AdminProperties;
import com.kursbul.api.config.JwtConfig;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * The challenge token of an admin sign-in that waits for the second factor: our own JWT (HS256, {@code kursbul.admin.two-factor-challenge-ttl},
 * default 5 minutes), claims {@code sub} = account id and {@code use = two_factor}. It proves only that the first factor passed; it is
 * never an access token (the access path demands {@code use = access}) and carries no role, no email and no secret.
 */
@Component
public class TwoFactorChallengeTokens {

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final AdminProperties props;
    private final Clock clock;

    public TwoFactorChallengeTokens(JwtEncoder encoder, JwtDecoder decoder, AdminProperties props, Clock clock) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.props = props;
        this.clock = clock;
    }

    public long ttlSeconds() {
        return props.twoFactorChallengeTtl().toSeconds();
    }

    public String issue(UUID accountId) {
        Instant now = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(accountId.toString())
                .issuedAt(now)
                .expiresAt(now.plus(props.twoFactorChallengeTtl()))
                .id(UUID.randomUUID().toString())
                .claim(JwtConfig.CLAIM_USE, JwtConfig.USE_TWO_FACTOR)
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    /** The account the challenge was issued for; empty for anything that is not a valid, unexpired challenge token. */
    public Optional<UUID> parse(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (!JwtConfig.USE_TWO_FACTOR.equals(jwt.getClaim(JwtConfig.CLAIM_USE))) {
                return Optional.empty();
            }
            return Optional.of(UUID.fromString(jwt.getSubject()));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }
}
