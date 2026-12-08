package com.kursbul.api.service.dues;

import com.kursbul.api.dto.export.ExportFile;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The aidat Excel of a provider or one course for a date range (doc 33, doc 24 style). The range is on the payment date ("Ödeme tarihi"). Names of
 * children and the kurum's notes are in the file, so the KVKK acknowledgement is required; the plan needs {@code EXPORT_EXCEL} (not {@code DUES}: the
 * export is a read), it counts against the export rate limit and one activity log entry records that it happened (never a value from the file).
 */
public interface DuesExportService {

    /**
     * @param courseId     null = every course of the provider; a course of another provider is a 404
     * @param from         first day (required)
     * @param to           last day, both included; null = {@code from}; at most 366 days
     * @param acknowledged the caller has seen the KVKK warning
     */
    ExportFile export(UUID providerId, UUID courseId, LocalDate from, LocalDate to, boolean acknowledged);
}
