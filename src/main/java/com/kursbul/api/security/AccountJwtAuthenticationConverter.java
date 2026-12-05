package com.kursbul.api.security;

import com.kursbul.api.config.JwtConfig;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.repository.account.AccountRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Runs after the JWT signature, expiry and issuer are verified. Loads the account from the database on every request:
 * the token only says who, and the rest (role, status, verified, token version) always comes from the database.
 * A deleted or disabled account, or an old token version (after password change / "log out everywhere"), gives 401.
 */
@Component
public class AccountJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    public static final String EMAIL_VERIFIED_AUTHORITY = "EMAIL_VERIFIED";

    private final AccountRepository accounts;

    public AccountJwtAuthenticationConverter(AccountRepository accounts) {
        this.accounts = accounts;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        // Our other tokens (the social signup token) use the same key: only a token made for access is accepted here.
        if (!JwtConfig.USE_ACCESS.equals(jwt.getClaim(JwtConfig.CLAIM_USE))) {
            throw invalid();
        }
        UUID accountId;
        try {
            accountId = UUID.fromString(jwt.getSubject());
        } catch (RuntimeException e) {
            throw invalid();
        }
        Object tv = jwt.getClaim("tv");
        if (!(tv instanceof Number tokenVersion)) {
            throw invalid();
        }
        AccountEntity account = accounts.findById(accountId).orElseThrow(AccountJwtAuthenticationConverter::invalid);
        if (account.getStatus() != AccountStatus.ACTIVE || account.getTokenVersion().longValue() != tokenVersion.longValue()) {
            throw invalid();
        }
        boolean verified = account.getEmailVerifiedAt() != null;
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ROLE_" + account.getAccountType().name()));
        if (verified) {
            authorities.add(new SimpleGrantedAuthority(EMAIL_VERIFIED_AUTHORITY));
        }
        return new AccountAuthentication(new AccountPrincipal(account.getId(), account.getAccountType(), verified, sessionOf(jwt)), authorities);
    }

    /** The session the token was issued for; null when the claim is missing or unreadable (the token still works, no session is "current"). */
    private static UUID sessionOf(Jwt jwt) {
        Object sid = jwt.getClaim(JwtConfig.CLAIM_SESSION);
        try {
            return sid == null ? null : UUID.fromString(sid.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static InvalidBearerTokenException invalid() {
        return new InvalidBearerTokenException("Invalid token");
    }
}
