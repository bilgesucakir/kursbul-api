package com.kursbul.api.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LogoutRequest(@NotBlank @Size(max = 200) String refreshToken) {

    @Override
    public String toString() {
        return "LogoutRequest[hidden]";
    }
}
