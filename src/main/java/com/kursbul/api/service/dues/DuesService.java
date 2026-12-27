package com.kursbul.api.service.dues;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.dues.DuesBulkRequest;
import com.kursbul.api.dto.dues.DuesBulkResponse;
import com.kursbul.api.dto.dues.DuesCancelRequest;
import com.kursbul.api.dto.dues.DuesCorrectRequest;
import com.kursbul.api.dto.dues.DuesCourseResponse;
import com.kursbul.api.dto.dues.DuesMultiPeriodRequest;
import com.kursbul.api.dto.dues.DuesRecordPageResponse;
import com.kursbul.api.dto.dues.DuesRecordRequest;
import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesRecordSort;
import com.kursbul.api.dto.dues.DuesStatusPageResponse;
import com.kursbul.api.dto.dues.DuesStatusSort;
import com.kursbul.api.dto.dues.DuesStudentsResponse;
import com.kursbul.api.dto.dues.DuesTotalsResponse;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Aidat takibi, the dues records of a provider (doc 33), for its managers (OWNER and STAFF, checked by the controller). Kursbul only records: a
 * period is paid when a record exists. Reads are always open; record, bulk, multiple periods, correct and cancel need the entitlement {@code DUES}
 * (403 {@code PLAN_FEATURE_NOT_INCLUDED} while enforcement is on and the plan lacks it). Every course is looked up together with the provider of the
 * path and every record together with its course (a foreign one is a 404).
 */
public interface DuesService {

    /**
     * The records of the period of {@code period} (default today) and the students "not recorded". A course that is free (or has no billing period or
     * price any more) still lists its old records, with {@code courseFree} true (see {@link DuesCourseResponse}); only new records are refused for it.
     */
    DuesCourseResponse list(UUID providerId, UUID courseId, LocalDate period, LocalDate periodEnd);

    /**
     * The students of the course, each with their own periods and which of them are paid: for a monthly or yearly course from the first aidat period (at most
     * 24 months back) to 11 months ahead; for a term or a lesson the date {@code period} (default today) plus the recorded ones; one period for a one-time course.
     */
    DuesStudentsResponse students(UUID providerId, UUID courseId, LocalDate period, LocalDate periodEnd);

    DuesRecordResponse record(UUID providerId, UUID courseId, DuesRecordRequest request);

    /** The same period for many students; already recorded students are skipped and listed. */
    DuesBulkResponse bulk(UUID providerId, UUID courseId, DuesBulkRequest request);

    /** Several periods of one student, each its own record; all or nothing. */
    List<DuesRecordResponse> multiPeriod(UUID providerId, UUID courseId, DuesMultiPeriodRequest request);

    DuesRecordResponse correct(UUID providerId, UUID courseId, UUID duesId, DuesCorrectRequest request);

    DuesRecordResponse cancel(UUID providerId, UUID courseId, UUID duesId, DuesCancelRequest request);

    /** One record with its names and version. */
    DuesRecordResponse get(UUID providerId, UUID courseId, UUID duesId);

    /** A student's records across the courses of the provider, cancelled ones too, newest period first. */
    PageResponse<DuesRecordResponse> studentHistory(UUID providerId, UUID studentId, int page, int size);

    /** Count and sum of the RECORDED records paid between {@code from} and {@code to}, per billing period and period start; {@code courseId} may be null. */
    DuesTotalsResponse totals(UUID providerId, UUID courseId, LocalDate from, LocalDate to);

    /**
     * The RECORDED payments of the provider, one row each, with the sum over every match. All filters are optional: the course, the student's name
     * ({@code q}, Turkish letters folded), and the payment date ({@code from} to {@code to}, both included, each may be left out). 404
     * {@code COURSE_NOT_FOUND} for a foreign {@code courseId}, 400 {@code INVALID_PERIOD} when {@code from} is after {@code to}.
     */
    DuesRecordPageResponse records(UUID providerId, UUID courseId, String q, LocalDate from, LocalDate to, DuesRecordSort sort, int page, int size);

    /**
     * The "paid until" view: every active student with an open enrolment today in the courses of the provider that have aidat (optionally one course),
     * with the latest recorded period and whether the period of today is recorded. Sorted by {@code sort} (default course name, then student name); paged in memory.
     * {@code q} keeps the students whose name contains it.
     * {@code overdueOnly} keeps only the rows with {@code overdue == true}. 404 {@code COURSE_NOT_FOUND} for a foreign {@code courseId}.
     */
    DuesStatusPageResponse status(UUID providerId, UUID courseId, String q, boolean overdueOnly, DuesStatusSort sort, int page, int size);
}
