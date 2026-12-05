package com.kursbul.api.service.export;

import com.kursbul.api.dto.export.ExportFile;
import java.time.LocalDate;
import java.util.UUID;

/**
 * The raw stats as an Excel file (doc 10 section 2, doc 24). It calls the same stats services as the JSON endpoints and
 * writes what they return, so the numbers are the same (and the groups under 5 of "who applies" are written as "&lt;5").
 * No personal data: the stats are aggregates.
 */
public interface StatsExportService {

    ExportFile stats(UUID providerId, LocalDate from, LocalDate to);
}
