package com.kursbul.api.service.account;

import com.kursbul.api.dto.account.IdentityResponse;
import com.kursbul.api.dto.account.LinkAppleRequest;
import com.kursbul.api.dto.account.LinkGoogleRequest;
import java.util.List;
import java.util.UUID;

/**
 * The sign-in methods of the signed-in account: list, link Google / Apple, unlink. Ownership is checked by the
 * controller (@access.isSelf); linking needs a verified email (SecurityConfig allow-list).
 */
public interface IdentityService {

    List<IdentityResponse> list(UUID accountId);

    IdentityResponse linkGoogle(UUID accountId, LinkGoogleRequest request, String ip);

    IdentityResponse linkApple(UUID accountId, LinkAppleRequest request, String ip);

    /** Removes a Google / Apple sign-in. The last way to log in cannot be removed. Unlinking Apple revokes its token. */
    void unlink(UUID accountId, UUID identityId);
}
