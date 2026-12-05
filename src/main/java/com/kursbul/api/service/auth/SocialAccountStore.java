package com.kursbul.api.service.auth;

import com.kursbul.api.dto.auth.SocialIdentity;
import com.kursbul.api.entity.account.AuthIdentityEntity;
import java.util.UUID;

/** The database steps of Google / Apple sign-in and linking, each in one short transaction (no network inside). */
public interface SocialAccountStore {

    enum Kind {
        /** The (method, subject) identity exists and its account is active. */
        EXISTING_IDENTITY,
        /** No identity, but a verified account has the same email: it can be linked. */
        LINKABLE_ACCOUNT,
        /** Nothing matches: the person has to finish a sign-up. */
        NEW_ACCOUNT
    }

    record Lookup(Kind kind, UUID accountId, UUID identityId) {
    }

    /**
     * Sign-in decision (login flow, doc 13). Throws 403 ACCOUNT_DISABLED, 409 ACCOUNT_EXISTS_UNVERIFIED (the email
     * belongs to an account that never verified it: linking would let whoever registered it first keep access) or
     * 400 SOCIAL_EMAIL_MISSING (Apple gave no email and there is no identity to go by).
     */
    Lookup lookup(SocialIdentity id);

    /** Marks a sign-in on an existing identity: last_used_at, a changed provider email, a new Apple refresh token. */
    void touch(UUID identityId, SocialIdentity id, String refreshTokenEnc);

    /**
     * Links a verified provider identity to an account. Idempotent when the identity already belongs to this account.
     * 409 IDENTITY_IN_USE when it belongs to another account; 409 METHOD_ALREADY_LINKED when this account already has a
     * different identity of the same provider.
     */
    AuthIdentityEntity link(UUID accountId, SocialIdentity id, String refreshTokenEnc);

    /**
     * Apple says the person revoked consent or deleted their Apple account: remove that identity and end every session
     * of the account. The account itself stays (doc 13). Unknown subjects are ignored (idempotent).
     */
    void removeAppleIdentityAndSessions(String subject);
}
