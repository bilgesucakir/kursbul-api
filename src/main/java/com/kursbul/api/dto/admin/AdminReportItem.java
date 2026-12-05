package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import java.time.Instant;
import java.util.UUID;

/** One row of the report queue. {@code reporter} is null when the reporter's account was deleted. */
public record AdminReportItem(UUID id, ReportTargetType targetType, UUID targetId, ReportStatus status, String reason, AdminPerson reporter,
                              Instant createdAt, Instant resolvedAt) {
}
