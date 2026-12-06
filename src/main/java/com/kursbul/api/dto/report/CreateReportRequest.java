package com.kursbul.api.dto.report;

import com.kursbul.api.entity.review.enums.ReportTargetType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Report a message, a course, a provider or a picture (IMAGE, doc 25). Reviews do not exist yet, so {@code REVIEW} is refused. */
public record CreateReportRequest(
        @NotNull ReportTargetType targetType,
        @NotNull UUID targetId,
        @NotBlank @Size(max = 500) String reason) {
}
