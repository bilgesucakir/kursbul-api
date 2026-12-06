package com.kursbul.api.dto.membership;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The signed transaction (JWS) that the iOS app gets from StoreKit 2 after a purchase. */
public record AppleAttachRequest(@NotBlank @Size(max = 60000) String signedTransaction) {
}
