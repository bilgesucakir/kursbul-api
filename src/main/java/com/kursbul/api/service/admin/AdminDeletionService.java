package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminDeletionResponse;
import java.util.UUID;

/**
 * Deletion by the platform admin (admin panel A2, doc 23 section 6). Each one runs the owner's own deletion, without the
 * re-authentication, and logs it in the same transaction. The softer actions (suspend, deactivate, unpublish) come first in the panel.
 */
public interface AdminDeletionService {

    /** The person's own deletion. 409 ADMIN_ACCOUNT_PROTECTED for admins (also oneself), 409 SOLE_PROVIDER_OWNER. */
    AdminDeletionResponse deleteAccount(UUID accountId, String note);

    /** The owner's own provider deletion: applications (their users told), courses, locations, pictures, threads, invitations. */
    AdminDeletionResponse deleteProvider(UUID providerId, String note);

    /** The provider's own course deletion: 409 COURSE_HAS_APPLICATIONS when it has applications (archive or unpublish it instead). */
    AdminDeletionResponse deleteCourse(UUID courseId, String note);
}
