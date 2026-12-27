package com.kursbul.api.service.application;

import com.kursbul.api.dto.application.ApplicationListSort;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.application.ProviderApplicationSummaryResponse;
import com.kursbul.api.dto.application.RejectRequest;
import com.kursbul.api.dto.application.RemoveRequest;
import com.kursbul.api.dto.application.TryoutInviteRequest;
import com.kursbul.api.dto.application.VersionRequest;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import java.util.UUID;

/**
 * The provider side of applications (doc 19). The controller lets in the provider's managers (OWNER and STAFF, doc 09
 * Q4b); this class looks every application up together with the provider id of the path (another provider's
 * application or course is a 404), and holds the status machine in one place ({@link #transition}).
 */
public interface ProviderApplicationService {

    PageResponse<ProviderApplicationSummaryResponse> list(UUID providerId, UUID courseId, ApplicationStatus status, Boolean unseen, String q,
                                                         ApplicationListSort sort, int page, int size);

    ApplicationResponse get(UUID providerId, UUID applicationId);

    ApplicationResponse review(UUID providerId, UUID applicationId, VersionRequest req);

    ApplicationResponse inviteToTryout(UUID providerId, UUID applicationId, TryoutInviteRequest req);

    ApplicationResponse accept(UUID providerId, UUID applicationId, VersionRequest req);

    ApplicationResponse reject(UUID providerId, UUID applicationId, RejectRequest req);

    ApplicationResponse remove(UUID providerId, UUID applicationId, RemoveRequest req);
}
