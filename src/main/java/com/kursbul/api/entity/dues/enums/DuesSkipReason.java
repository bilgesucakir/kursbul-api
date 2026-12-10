package com.kursbul.api.entity.dues.enums;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Why a student got no new record in a bulk request ({@code skipped[].reason}, doc 33 section 5). The JSON value is the constant name and is stable.
 * A student that is not enrolled for the period is <b>not</b> a skip: it fails the whole request (400 {@code STUDENT_NOT_ENROLLED}), and nothing is saved.
 */
@Schema(description = "Why a student was skipped by a bulk record. ALREADY_RECORDED: the student already has a RECORDED (not cancelled) record for this period "
        + "(for a YEARLY course also an overlapping 12 month period), so nothing new was made and the existing record is kept. "
        + "These are all the values; a student that is not enrolled for the period fails the whole request with 400 STUDENT_NOT_ENROLLED instead.",
        allowableValues = {"ALREADY_RECORDED"})
public enum DuesSkipReason {
    /** The student already has a RECORDED record for the period (yearly: an overlapping year); the existing record stays. */
    ALREADY_RECORDED
}
