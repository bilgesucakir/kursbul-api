package com.kursbul.api.dto.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LinkGoogleRequest(@NotBlank @Size(max = 4096) String idToken) {

    @Override
    public String toString() {
        return "LinkGoogleRequest[hidden]";
    }
}
