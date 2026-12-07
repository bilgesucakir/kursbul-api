package com.kursbul.api.dto.auth;

import java.util.List;

/** Two-factor is on now. The one-time recovery codes are shown only here, once; only their hashes are stored. */
public record TwoFactorConfirmResponse(List<String> recoveryCodes) {

    @Override
    public String toString() {
        return "TwoFactorConfirmResponse[hidden]";
    }
}
