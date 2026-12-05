package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminReportDetail;
import com.kursbul.api.dto.admin.AdminReportItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import java.util.UUID;

/**
 * The admin side of reports (doc 21, doc 23): the queue, the detail with the context of the target, and closing a report as
 * resolved or dismissed. Closing does NOT act on the target; moderation actions are separate calls ({@link AdminModerationService}).
 * Viewing a report is written to the activity log (it can show message text).
 */
public interface AdminReportService {

    /** The queue: OPEN reports first, oldest first; then the closed ones, oldest first. Filters are optional. */
    PageResponse<AdminReportItem> list(ReportStatus status, ReportTargetType targetType, int page, int size);

    AdminReportDetail get(UUID reportId);

    AdminReportItem resolve(UUID reportId, String note);

    AdminReportItem dismiss(UUID reportId, String note);
}
