package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The dues of one course for one period (doc 33): the records of the period (RECORDED and CANCELLED, oldest payment first) and the students that
 * are "not recorded". {@code reference} is the date the period was chosen with (the first day of the month for a monthly course; today for a
 * one-time course). {@code recordedCount} and {@code recordedTotal} count the RECORDED records only (a cancelled record is not paid).
 *
 * <p>A course that became <b>free</b> (or has no billing period or price any more) still lists its old records: {@code courseFree} is true,
 * {@code billingPeriod}, {@code priceAmount} are null, {@code notRecorded} is empty, and {@code records} are the records whose own period holds the
 * {@code period} that was asked for (newest period first), or all records of the course when no {@code period} was given ({@code reference} is then null).
 *
 * <p>{@code reminder} is the payment reminder setting of the course (doc 33 section 17), so the web needs no extra call.
 */
public record DuesCourseResponse(UUID courseId, BillingPeriod billingPeriod, BigDecimal priceAmount, String currency, LocalDate reference,
                                 List<DuesRecordResponse> records, List<DuesNotRecordedResponse> notRecorded, int recordedCount,
                                 BigDecimal recordedTotal, boolean courseFree, DuesReminderResponse reminder) {
}
