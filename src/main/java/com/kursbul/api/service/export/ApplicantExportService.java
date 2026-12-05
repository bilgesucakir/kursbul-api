package com.kursbul.api.service.export;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import java.util.Set;
import java.util.UUID;

/**
 * The applicant / student list of one course as an Excel file (doc 10 section 2, doc 24). The file holds personal data of
 * minors, so: the caller must have acknowledged the KVKK warning, health fields are only written on request, the course
 * is looked up together with the provider of the path (a foreign course is a 404), the export is counted against the rate
 * limit, and one activity log entry records that it happened (course id, row count, flags; never a value from the file).
 * No account id or account email is read: the rows come from the application only.
 */
public interface ApplicantExportService {

    /**
     * @param statuses      which statuses to include; null or empty = every status
     * @param includeHealth height, weight (sports) and support needs; default off
     * @param acknowledged  the caller has seen the KVKK warning (the provider becomes the data controller of the file)
     */
    ExportFile applicants(UUID providerId, UUID courseId, Set<ApplicationStatus> statuses, boolean includeHealth, boolean acknowledged);
}
