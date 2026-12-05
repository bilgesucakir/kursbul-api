package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Apple gives the name only on the first sign-in, to the app; the app passes it here. The name is only a hint for
 * the sign-up form: one that breaks the name rule ({@link Text#PERSON_NAME}) is dropped, not refused, so the
 * sign-in itself never fails over it. The user types the name again on the form.
 */
public record AppleSignInRequest(
        @NotBlank @Size(max = 4096) String identityToken,
        @NotBlank @Size(max = 200) String rawNonce,
        @Size(max = 2048) String authorizationCode,
        String firstName,
        String lastName,
        @Size(max = 100) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String deviceLabel) {

    public AppleSignInRequest {
        authorizationCode = Text.trimToNull(authorizationCode);
        firstName = Text.nameOrNull(firstName);
        lastName = Text.nameOrNull(lastName);
        deviceLabel = Text.trimToNull(deviceLabel);
    }

    @Override
    public String toString() {
        return "AppleSignInRequest[hidden]";
    }
}
