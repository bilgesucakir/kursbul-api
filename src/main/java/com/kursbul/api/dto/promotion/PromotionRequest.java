package com.kursbul.api.dto.promotion;

import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Create (POST) or fully replace (PUT) a promotion (doc 28). {@code version} is required on a replace (400 VERSION_REQUIRED, 409
 * STALE_VERSION) and ignored on create. {@code status} is DRAFT or ACTIVE (ENDED only through the end route: 400
 * PROMOTION_STATUS_INVALID); left out it is DRAFT on create and unchanged on a replace. {@code url} is an absolute https address
 * (400 INVALID_URL), {@code endsAt} must be after {@code startsAt} (400 INVALID_PROMOTION_PERIOD). {@code code} is letters,
 * digits, dot, dash and underscore. There is no logo field yet (doc 28 section 5).
 */
public record PromotionRequest(
        @NotBlank @Size(max = 100) String sponsorName,
        @NotBlank @Size(max = 100) String titleTr,
        @NotBlank @Size(max = 100) String titleEn,
        @Size(max = 1000) String bodyTr,
        @Size(max = 1000) String bodyEn,
        @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9._-]*") String code,
        @Size(max = 300) String url,
        @NotNull Instant startsAt,
        @NotNull Instant endsAt,
        PromotionStatus status,
        @Min(0) @Max(9999) Integer sortOrder,
        Integer version) {
}
