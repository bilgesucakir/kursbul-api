package com.kursbul.api.dto.account;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Re-authentication for deletion: the current password, a DELETE_ACCOUNT code (accounts without a password), or a
 * fresh Google ID token / Apple identity token (+ rawNonce) of an identity of this account.
 */
public record DeleteAccountRequest(
        @Size(max = 128) String password,
        @Pattern(regexp = "^[0-9]{6}$") String code,
        @Size(max = 4096) String googleIdToken,
        @Size(max = 4096) String appleIdentityToken,
        @Size(max = 200) String rawNonce) {

    @Override
    public String toString() {
        return "DeleteAccountRequest[hidden]";
    }
}
