package com.kursbul.api.dto.provider;

import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record InvitationRequest(@NotBlank @Email @Size(max = 254) String email, @NotNull ProviderMemberRole role) {
}
