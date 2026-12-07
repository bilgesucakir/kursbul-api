package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.provider.enums.ProviderType;
import java.time.Instant;
import java.util.UUID;

/**
 * A row of the admin provider list (admin panel 3.4). {@code city} is the city of the primary venue (null without one); {@code planCode} is the
 * provider's plan row (as on the provider view). No email, phone or member names: the provider view has the members.
 */
public record AdminProviderItem(UUID id, String name, ProviderType providerType, String city, boolean active, boolean publiclyVisible,
                                String planCode, long courseCount, Instant createdAt) {
}
