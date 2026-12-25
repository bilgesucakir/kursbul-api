package com.kursbul.api.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The purchase token that the Android app gets from Google Play Billing after a purchase. */
public record GoogleAttachRequest(@NotBlank @Size(max = 4000) String purchaseToken) {
}
