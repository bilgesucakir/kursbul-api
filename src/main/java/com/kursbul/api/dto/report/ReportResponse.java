package com.kursbul.api.dto.report;

import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import java.time.Instant;
import java.util.UUID;

/** A report as its reporter sees it: minimal on purpose (what was decided is the admin's business, step 9). */
public record ReportResponse(UUID id, ReportTargetType targetType, ReportStatus status, Instant createdAt) {
}
