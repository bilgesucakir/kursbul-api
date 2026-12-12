package com.kursbul.api.service.dues;

import com.kursbul.api.dto.dues.DuesReminderRequest;
import com.kursbul.api.dto.dues.DuesReminderResponse;
import java.util.UUID;

/**
 * The payment reminder setting of a MONTHLY course (doc 33 section 17), for the managers of the provider (OWNER and STAFF, checked by the controller).
 * Reading is never gated; setting and turning off need the entitlement {@code DUES} like the other dues writes. Every course is looked up together with
 * the provider of the path (a foreign one is a 404).
 */
public interface DuesReminderService {

    DuesReminderResponse get(UUID providerId, UUID courseId);

    /** 400 {@code DUES_REMINDER_MONTHLY_ONLY} for a course that is free or not MONTHLY; 400 {@code VALIDATION_FAILED} for start after end. Logged. */
    DuesReminderResponse put(UUID providerId, UUID courseId, DuesReminderRequest request);

    /** Turns the reminders off (idempotent). Logged when they were on. */
    void delete(UUID providerId, UUID courseId);
}
