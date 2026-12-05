package com.kursbul.api.client;

import com.kursbul.api.config.SocialProperties;
import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.enums.AuthMethod;
import java.time.Clock;
import java.util.Set;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Google ID token: issuer accounts.google.com, audience in GOOGLE_CLIENT_IDS, a verified email (email_verified true).
 */
@Component
public class GoogleTokenVerifier extends AbstractSocialTokenVerifier {

    public static final String JWKS_URI = "https://www.googleapis.com/oauth2/v3/certs";

    public GoogleTokenVerifier(SocialJwtDecoders decoders, SocialProperties props, Clock clock) {
        super(decoders.google(), Set.of("accounts.google.com", "https://accounts.google.com"), props.googleClientIds(), props, clock);
    }

    @Override
    public AuthMethod method() {
        return AuthMethod.GOOGLE;
    }

    @Override
    public SocialIdentity verify(String token, String rawNonce) {
        Checked checked = check(token);
        Jwt jwt = checked.jwt();
        String email = cleanEmail(jwt.getClaim("email"));
        if (email == null || !truthy(jwt.getClaim("email_verified"))) {
            throw invalid();
        }
        return new SocialIdentity(AuthMethod.GOOGLE, jwt.getSubject(), email, false, checked.audience(), jwt.getIssuedAt(),
                cleanName(jwt.getClaim("given_name")), cleanName(jwt.getClaim("family_name")));
    }
}
