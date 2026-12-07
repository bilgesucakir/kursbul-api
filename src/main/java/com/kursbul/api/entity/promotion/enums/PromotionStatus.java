package com.kursbul.api.entity.promotion.enums;

/** Where a sponsor promotion is (doc 28). Users see it only while ACTIVE and between its dates. */
public enum PromotionStatus {
    /** Being prepared by the admin; never shown. Only a draft can be deleted. */
    DRAFT,
    /** Shown to signed-in users between {@code startsAt} and {@code endsAt}. */
    ACTIVE,
    /** Ended by the admin; never shown again and not editable. */
    ENDED
}
