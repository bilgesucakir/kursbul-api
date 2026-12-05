package com.kursbul.api.dto.provider;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Re-authentication for deleting a provider: the current password, or a DELETE_PROVIDER code (accounts without a password). */
public record DeleteProviderRequest(
        @Size(max = 128) String password,
        @Pattern(regexp = "^[0-9]{6}$") String code) {

    @Override
    public String toString() {
        return "DeleteProviderRequest[hidden]";
    }
}
