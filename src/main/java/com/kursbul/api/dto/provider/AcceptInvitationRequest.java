package com.kursbul.api.dto.provider;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AcceptInvitationRequest(@NotBlank @Size(max = 200) String token) {

    @Override
    public String toString() {
        return "AcceptInvitationRequest[hidden]";
    }
}
