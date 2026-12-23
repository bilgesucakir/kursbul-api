package com.kursbul.api.dto.membership;

import com.kursbul.api.entity.membership.enums.MembershipState;
import java.time.Instant;
import java.util.List;

/**
 * The membership of a provider as its managers see it (doc 27). The payer is never named: staff only learn whether
 * the caller is the payer ({@code purchasedByYou}). {@code purchaseHint} is always {@code "app"}: the membership is
 * bought only in the app (doc 09 Q55), the web shows "get your membership in the app".
 *
 * @param planCode  the plan of the running membership ({@code STARTER} or {@code PRO}), null when the state is NONE
 * @param freeTrial the running period is the plan's free month (the store's free trial, no payment yet); it ends at {@code expiresAt}.
 *                  So there are four cases: Başlangıç, Başlangıç in the free month, Pro, Pro in the free month (owner 2026-12-23)
 * @param source    APP_STORE or GOOGLE_PLAY, else null. The apps show "managed on Google Play" and hide the buy and cancel buttons
 *                  when it is not the store of the device
 * @param enforce   false while the rules are switched off (every provider then has the PRO entitlements)
 */
public record MembershipResponse(MembershipState state, String planCode, boolean freeTrial, Instant expiresAt,
                                 String source, Boolean autoRenew, boolean purchasedByYou, List<EntitlementResponse> entitlements,
                                 boolean enforce, String purchaseHint) {
}
