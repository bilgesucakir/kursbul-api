package com.kursbul.api.dto.coursejoin;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** The code goes in the body (POST), never in a URL, so it does not reach an access log. */
public record JoinCodeLookupRequest(@NotBlank @Size(max = 32) String code) {

    @Override
    public String toString() {
        return "JoinCodeLookupRequest[hidden]";
    }
}
