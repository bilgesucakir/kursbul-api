package com.kursbul.api.service.dues;

import com.kursbul.api.dto.dues.DuesWindowRequest;
import com.kursbul.api.dto.dues.DuesWindowResponse;
import java.util.UUID;

/**
 * The payment dates of a ONE_TIME course (doc 33 section 18), for the managers of the provider (OWNER and STAFF, checked by the controller). Reading is
 * never gated; setting and removing need the entitlement {@code DUES}. A foreign course is a 404.
 */
public interface DuesWindowService {

    DuesWindowResponse get(UUID providerId, UUID courseId);

    /**
     * 400 {@code DUES_WINDOW_ONE_TIME_ONLY} for a course that is free or not ONE_TIME; 400 {@code VALIDATION_FAILED} for start after end or a date
     * before 2000 or more than two years ahead. Logged.
     */
    DuesWindowResponse put(UUID providerId, UUID courseId, DuesWindowRequest request);

    /** Removes the dates (idempotent). Logged when they were set. */
    void delete(UUID providerId, UUID courseId);
}
