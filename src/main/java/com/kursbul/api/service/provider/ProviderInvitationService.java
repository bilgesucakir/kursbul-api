package com.kursbul.api.service.provider;

import com.kursbul.api.dto.provider.InvitationRequest;
import com.kursbul.api.dto.provider.InvitationResponse;
import com.kursbul.api.dto.provider.ProviderResponse;
import java.util.List;
import java.util.UUID;

/**
 * Manager invitations (doc 15). An owner invites an email address with a role; the raw token (32 random bytes) goes
 * only into the email, the database keeps its HMAC hash. The invitee, logged in with the account that has that email,
 * accepts with the token. Invites last 7 days and can be revoked. Inviting the same email again replaces the open invite.
 */
public interface ProviderInvitationService {

    InvitationResponse invite(UUID providerId, InvitationRequest req);

    /** Open invitations: not accepted, not revoked, not expired. */
    List<InvitationResponse> list(UUID providerId);

    void revoke(UUID providerId, UUID invitationId);

    /**
     * The caller (a verified PROVIDER_MANAGER, checked by the controller) joins the provider. The account's email must
     * equal the invited email. Unknown, expired, revoked and used tokens all give the same 400 INVALID_INVITATION.
     */
    ProviderResponse accept(String token, String ip);
}
