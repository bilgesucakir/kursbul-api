package com.kursbul.api.dto.provider;

import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import jakarta.validation.constraints.NotNull;

public record ChangeRoleRequest(@NotNull ProviderMemberRole role) {
}
