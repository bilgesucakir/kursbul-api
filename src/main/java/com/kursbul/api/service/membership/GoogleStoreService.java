package com.kursbul.api.service.membership;

import com.kursbul.api.dto.membership.GoogleAttachRequest;
import com.kursbul.api.dto.membership.GoogleNotificationRequest;
import com.kursbul.api.dto.membership.MembershipResponse;
import java.util.UUID;

/** Google Play purchases of a provider membership (docs/27-api-membership.md). */
public interface GoogleStoreService {

    /**
     * Google's Real-time developer notification. It only says that something changed for a purchase token; what is true is always read
     * from Google. 503 when Google cannot be asked, so Pub/Sub sends it again; otherwise 200, also when it maps to nothing.
     */
    void handleNotification(GoogleNotificationRequest request, String ip);

    /**
     * The owner of a provider hands in the purchase token the Android app got from Play Billing. The purchase's obfuscated account id
     * must be the provider id. Creates or updates the membership, records the caller as the payer and acknowledges the purchase.
     */
    MembershipResponse attach(UUID providerId, GoogleAttachRequest request);
}
