package com.kursbul.api.dto.coursejoin;

import java.util.UUID;

/**
 * Accept a join. {@code studentId}: match it to that existing student of the provider; without it a new student is created. The body may be left out.
 * {@code keepDiscountedPrice = true} stores the course's discounted price (İndirim) as the new enrolment's personal aidat amount (doc 33): 409
 * {@code NO_ACTIVE_DISCOUNT} when the course has no active discount; ignored when the student is already enrolled in the course.
 */
public record AcceptJoinRequest(UUID studentId, Boolean keepDiscountedPrice) {
}
