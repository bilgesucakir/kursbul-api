package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.DeleteAccountRequest;
import java.util.UUID;

/**
 * Deletes an account for real (doc 07): the account row (the database cascades to identities, tokens, codes, consents,
 * applications, reviews...) and the activity log entries, which have no foreign key and are deleted explicitly.
 * <p>Needs re-authentication: the current password, or for accounts without a password a DELETE_ACCOUNT email code
 * or a fresh Google ID token / Apple identity token (+ rawNonce) of this account (issued in the last 5 minutes). An account that is the only OWNER of a provider cannot be deleted
 * until ownership is handed over (409 SOLE_PROVIDER_OWNER).
 */
public interface AccountDeletionService {

    boolean hasPassword(UUID accountId);

    void delete(UUID accountId, DeleteAccountRequest request, String ip);

    /**
     * The same deletion without re-authentication, for the platform admin (doc 23, admin panel A2). Still refuses an account that is
     * the only OWNER of a provider (409 SOLE_PROVIDER_OWNER); 404 ACCOUNT_NOT_FOUND. The admin rules (no admin accounts) are the caller's.
     */
    void deleteWithoutReauthentication(UUID accountId);
}
