package com.kursbul.api.dto.account;

import com.kursbul.api.entity.account.enums.DevicePlatform;
import java.time.Instant;
import java.util.UUID;

/** A registered phone. The token is not echoed back; the app keeps the id to remove it at sign-out. */
public record DeviceResponse(UUID id, DevicePlatform platform, Instant lastSeenAt, Instant createdAt) {
}
