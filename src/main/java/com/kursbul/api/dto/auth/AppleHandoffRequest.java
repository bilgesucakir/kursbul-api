package com.kursbul.api.dto.auth;

import com.kursbul.api.util.Text;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** The Android app collects what Apple posted to the callback: the handoff code from the redirect and its own raw nonce. */
public record AppleHandoffRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = "^[A-Za-z0-9_-]*$") String handoff,
        @NotBlank @Size(max = 200) String rawNonce,
        @Size(max = 100) @Pattern(regexp = "^[^\\p{Cntrl}]*$") String deviceLabel) {

    public AppleHandoffRequest {
        deviceLabel = Text.trimToNull(deviceLabel);
    }

    @Override
    public String toString() {
        return "AppleHandoffRequest[hidden]";
    }
}
