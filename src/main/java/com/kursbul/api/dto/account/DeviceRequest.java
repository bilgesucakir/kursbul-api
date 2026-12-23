package com.kursbul.api.dto.account;

import com.kursbul.api.entity.account.enums.DevicePlatform;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** A phone's push token (docs/35-api-push.md). WEB is refused until browser push exists. */
public record DeviceRequest(@NotNull DevicePlatform platform,
                            @NotBlank @Size(max = 512) @Pattern(regexp = "^[A-Za-z0-9_:\\-.]+$") String token) {
}
