package com.kursbul.api.service.dues;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.dues.DuesBulkRequest;
import com.kursbul.api.dto.dues.DuesBulkResponse;
import com.kursbul.api.dto.dues.DuesCancelRequest;
import com.kursbul.api.dto.dues.DuesCorrectRequest;
import com.kursbul.api.dto.dues.DuesCourseResponse;
import com.kursbul.api.dto.dues.DuesMultiPeriodRequest;
import com.kursbul.api.dto.dues.DuesRecordRequest;
import com.kursbul.api.dto.dues.DuesRecordResponse;
import com.kursbul.api.dto.dues.DuesTotalsResponse;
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

    /** The records of the period of {@code period} (default today) and the students "not recorded". 400 {@code DUES_COURSE_FREE} for a free course. */
    DuesCourseResponse list(UUID providerId, UUID courseId, LocalDate period);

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
}
