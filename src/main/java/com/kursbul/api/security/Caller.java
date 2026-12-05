package com.kursbul.api.security;

import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.exception.ApiException;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** The authenticated caller of the current request (loaded from the database by the security filter, never from the token). */
public final class Caller {

    private Caller() {
    }

    public static AccountPrincipal current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AccountPrincipal p) {
            return p;
        }
        throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Authentication is required.");
    }

    public static UUID accountId() {
        return current().accountId();
    }

    public static boolean isAdmin() {
        return current().accountType() == AccountType.ADMIN;
    }

    /** The activity-log role of an account acting on a provider: ADMIN for admins, else its member role. */
    public static ActorRole actorRole(ProviderMemberRole memberRole) {
        if (isAdmin()) {
            return ActorRole.ADMIN;
        }
        return memberRole == ProviderMemberRole.OWNER ? ActorRole.OWNER : ActorRole.STAFF;
    }
}
