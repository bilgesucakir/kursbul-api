package com.kursbul.api.dto.dues;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A student with an enrolment that covers the period, from the first aidat period on, and no RECORDED record for it ("kaydı yok", doc 33). Computed
 * on every request, never stored. {@code periodStart} / {@code periodEnd} are the period of this student (for a yearly course it starts at the
 * student's own first dues month); {@code prefillAmount} is the pre-filled amount and {@code personalAmount} the student's own amount (null = the
 * course's regular price).
 */
public record DuesNotRecordedResponse(UUID studentId, String firstName, String lastName, boolean passive, UUID enrolmentId, LocalDate periodStart,
                                      LocalDate periodEnd, BigDecimal prefillAmount, BigDecimal personalAmount) {
}
