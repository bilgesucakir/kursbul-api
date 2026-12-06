package com.kursbul.api.service.provider;

import com.kursbul.api.dto.provider.DeleteProviderRequest;
import java.util.UUID;

/**
 * Deletes a provider for real (doc 07, "Provider deletion"). Only an OWNER, and only after re-authentication with the
 * current password or, for accounts without a password, a DELETE_PROVIDER code sent by email. The database cascades
 * to members (the manager accounts stay), key people, locations, courses and their children, images, conversations,
 * export jobs and invitations. The provider's activity log is deleted too; the deletion itself is logged without a
 * provider scope (and without any personal value), so it survives.
 */
public interface ProviderDeletionService {

    /** Sends a DELETE_PROVIDER code. Only for owners without a password (the others confirm with the password). */
    void sendCode(UUID providerId, String ip);

    /** Failed attempts are saved (noRollbackFor), so five wrong codes really kill the code. */
    void delete(UUID providerId, DeleteProviderRequest request, String ip);

    /**
     * The same deletion (applications deleted and their users told, activity log, the provider row and its cascade) without the owner
     * check and re-authentication, for the platform admin (doc 23, admin panel A2). 404 PROVIDER_NOT_FOUND. The caller logs it.
     */
    void deleteWithoutReauthentication(UUID providerId);
}
