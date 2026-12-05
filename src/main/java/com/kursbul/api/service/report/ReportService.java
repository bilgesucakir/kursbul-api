package com.kursbul.api.service.report;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.report.CreateReportRequest;
import com.kursbul.api.dto.report.ReportResponse;
import java.util.UUID;

/**
 * Reports (doc 21): create and list the reporter's own. Handling them (the admin queue) is API step 9. A reporter can
 * only report what they can see: a message of a thread they are part of, or a public course or provider. Anything else
 * answers 404, exactly like an id that does not exist. The text of a reported message is not copied anywhere.
 */
public interface ReportService {

    ReportResponse create(UUID accountId, CreateReportRequest req);

    PageResponse<ReportResponse> list(UUID accountId, int page, int size);
}
