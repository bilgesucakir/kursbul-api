package com.kursbul.api.service.attendance;

import com.kursbul.api.dto.attendance.AttendanceCountResponse;
import com.kursbul.api.dto.export.ExportFile;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The yoklama Excel for a date range (doc 32, doc 24 style): of one course, or of all courses of the provider (optionally narrowed to one). Personal
 * data of children and the kurum's notes are in the file, so the KVKK acknowledgement is required, the course is looked up together with the provider
 * of the path, the plan needs {@code EXPORT_EXCEL} (the same as every Excel export, not {@code ATTENDANCE}: the export is a read), it counts against
 * the export rate limit and one activity log entry records that it happened (ids and counts, never a value from the file).
 */
public interface AttendanceExportService {

    /**
     * @param from         first Turkish calendar day (required)
     * @param to           last day, both included; null = {@code from} (one day); at most 366 days after {@code from}
     * @param acknowledged the caller has seen the KVKK warning
     */
    ExportFile export(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged);

    /** The same for all courses of the provider, with a {@code Kurs} column; {@code courseId} (may be null) narrows it to one course (404 for a foreign one). */
    ExportFile exportOfProvider(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged);

    /** How many yoklamas there are to export, over all courses and days. */
    AttendanceCountResponse count(UUID providerId);
}
