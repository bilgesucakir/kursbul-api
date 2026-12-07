package com.kursbul.api.dto.promotion;

import java.time.Instant;
import java.util.UUID;

/** A promotion on the users' page, in the account's language (doc 28). {@code code} and {@code url} can be null. */
public record PromotionResponse(UUID id, String sponsorName, String title, String body, String code, String url, Instant endsAt) {
}
