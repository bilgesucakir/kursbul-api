package com.kursbul.api.dto.auth;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** The first code from the authenticator app, to confirm the enrolment. Exactly 6 digits. */
public record TwoFactorCodeRequest(@NotBlank @Pattern(regexp = "^[0-9]{6}$") String code) {

    @Override
    public String toString() {
        return "TwoFactorCodeRequest[hidden]";
    }
}
