package com.kursbul.api.service.membership;

import com.kursbul.api.dto.membership.AppleAttachRequest;
import com.kursbul.api.dto.membership.MembershipResponse;
import java.util.UUID;

/**
 * Apple purchases (docs/27-api-membership.md): the App Store Server Notifications V2 and the app's "attach my purchase" call.
 * Every signed value is verified against the Apple root before it is used. Without {@code kursbul.store.apple.bundle-id}
 * both answer 503 {@code STORE_NOT_CONFIGURED}.
 */
public interface AppleStoreService {

    /**
     * Apple's notification. A verified notification always ends in 200 (stored once, idempotent by its UUID, even when it maps to
     * nothing); a bad signature, bundle id or environment is 400.
     */
    void handleNotification(String signedPayload, String ip);

    /**
     * The owner of a provider hands in the signed transaction the iOS app got from StoreKit 2. The transaction's
     * {@code appAccountToken} must be the provider id. Creates or updates the membership and records the caller as the payer.
     */
    MembershipResponse attach(UUID providerId, AppleAttachRequest request);
}
