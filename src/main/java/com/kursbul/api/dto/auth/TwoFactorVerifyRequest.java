package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The second step of an admin sign-in: the challenge token from the first step and a 6-digit code (or a recovery code like {@code ABCDE-FGHJK}). */
public record TwoFactorVerifyRequest(
        @NotBlank @Size(max = 2000) String challengeToken,
        @NotBlank @Size(max = 20) @Pattern(regexp = "^[0-9A-Za-z -]*$") String code,
        @Size(max = 100) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String deviceLabel) {

    public TwoFactorVerifyRequest {
        deviceLabel = Text.trimToNull(deviceLabel);
    }

    @Override
    public String toString() {
        return "TwoFactorVerifyRequest[hidden]";
    }
}
