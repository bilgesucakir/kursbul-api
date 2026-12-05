package com.kursbul.api.dto.provider;

import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import java.time.Instant;
import java.util.UUID;

/** An open invitation. Never contains the token (it only travels by email). */
public record InvitationResponse(UUID id, String email, ProviderMemberRole role, Instant expiresAt, Instant createdAt) {
}
