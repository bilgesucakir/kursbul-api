package com.kursbul.api.service.auth.support;

import com.kursbul.api.config.JwtConfig;
import com.kursbul.api.config.SecurityProperties;
import com.kursbul.api.entity.account.AccountEntity;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

/**
 * Creates the short-lived access token (JWT, HS256). Claims: sub = account id, tv = token version, iat, exp,
 * iss, jti, use = access. No roles, no email, no names: those are read from the database on every request.
 * Reusable by every sign-in method (password now, Google / Apple in part 2).
 */
@Component
public class TokenIssuer {

    public record AccessToken(String value, long expiresInSeconds) {
    }

    private final JwtEncoder encoder;
    private final Clock clock;
    private final SecurityProperties props;

    public TokenIssuer(JwtEncoder encoder, Clock clock, SecurityProperties props) {
        this.encoder = encoder;
        this.clock = clock;
        this.props = props;
    }

    /** @param sessionId the refresh token family this token belongs to (claim {@code sid}), so the API can tell which session is "current" */
    public AccessToken issueAccessToken(AccountEntity account, UUID sessionId) {
        Instant now = clock.instant();
        Instant expires = now.plus(props.accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER)
                .subject(account.getId().toString())
                .issuedAt(now)
                .expiresAt(expires)
                .id(UUID.randomUUID().toString())
                .claim(JwtConfig.CLAIM_USE, JwtConfig.USE_ACCESS)
                .claim("tv", account.getTokenVersion())
                .claim(JwtConfig.CLAIM_SESSION, sessionId.toString())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(token, props.accessTokenTtl().toSeconds());
    }
}
