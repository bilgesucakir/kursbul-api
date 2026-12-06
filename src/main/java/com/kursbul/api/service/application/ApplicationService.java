package com.kursbul.api.service.application;

import com.kursbul.api.dto.application.ApplicationRequest;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ApplicationSummaryResponse;
import com.kursbul.api.dto.application.MyCourseResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import java.util.UUID;

/**
 * The applicant side of applications (doc 19): submit, Başvurularım, withdraw, leave, Kurslarım. The controller
 * lets in the account itself only (@access.isSelf); every application is looked up together with the account of the
 * path, so another account's application is a 404. All rules of the form (docs 03, 05, 07) are checked here, in the
 * order: course visible (404) and open (409), daily limit (429), then the form (400), then the duplicate check (409).
 */
public interface ApplicationService {

    ApplicationResponse submit(UUID accountId, ApplicationRequest req);

    PageResponse<ApplicationSummaryResponse> list(UUID accountId, ApplicationStatus status, int page, int size);

    ApplicationResponse get(UUID accountId, UUID applicationId);

    /** Kurslarım: the ACCEPTED applications whose course still exists. */
    PageResponse<MyCourseResponse> myCourses(UUID accountId, int page, int size);

    ApplicationResponse withdraw(UUID accountId, UUID applicationId);

    ApplicationResponse leave(UUID accountId, UUID applicationId);

    /**
     * Withdraws the health data consent of the application (docs/26-api-legal.md): the active HEALTH_DATA consent rows get
     * {@code withdrawn_at}, the health row (height, weight, support needs) is deleted, the provider's managers get a short
     * in-app note. The application stays. 404 APPLICATION_NOT_FOUND for another account's application, 404
     * HEALTH_CONSENT_NOT_FOUND when there is no active health consent.
     */
    void withdrawHealthConsent(UUID accountId, UUID applicationId);
}
