package com.kursbul.api.dto.promotion;

import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import java.time.Instant;
import java.util.UUID;

/** A promotion as the admin sees it: both languages, the status and the version. {@code shownNow} = ACTIVE and between the dates. */
public record AdminPromotionResponse(
        UUID id,
        Integer version,
        String sponsorName,
        String titleTr,
        String titleEn,
        String bodyTr,
        String bodyEn,
        String code,
        String url,
        Instant startsAt,
        Instant endsAt,
        PromotionStatus status,
        Integer sortOrder,
        boolean shownNow,
        UUID createdBy,
        Instant createdAt,
        Instant updatedAt) {
}
