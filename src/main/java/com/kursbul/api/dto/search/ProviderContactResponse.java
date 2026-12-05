package com.kursbul.api.dto.search;

/**
 * The provider's own business contact (the {@code phone} and {@code email} of the provider, not of any manager account).
 * Intentionally public (Q60); the client must label them as public. At least one is set.
 */
public record ProviderContactResponse(String phone, String email) {
}
