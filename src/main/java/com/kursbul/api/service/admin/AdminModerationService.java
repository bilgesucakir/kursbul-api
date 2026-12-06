package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminCourseResponse;
import com.kursbul.api.dto.admin.AdminImageResponse;
import com.kursbul.api.dto.admin.AdminMessageResponse;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import java.util.UUID;

/**
 * The moderation actions of the admin (doc 23). Each one changes one thing, writes one activity-log entry in the same
 * transaction, and answers 409 when there is nothing to change (so a double click is visible, not silent).
 * A report is closed separately ({@link AdminReportService}); closing never triggers any of these.
 */
public interface AdminModerationService {

    /** Hides the provider and its courses from the public and stops sending in its chat threads (doc 18, doc 21). Reading stays. */
    AdminProviderResponse deactivateProvider(UUID providerId, String rawNote);

    AdminProviderResponse activateProvider(UUID providerId, String rawNote);

    /**
     * Suspends an account: status DISABLED, every refresh token revoked and the token version bumped, so the person is logged out at
     * once and login answers 403 ACCOUNT_DISABLED (doc 13). An admin account (also the caller's own) cannot be suspended.
     */
    AdminAccountResponse suspendAccount(UUID accountId, String rawNote);

    AdminAccountResponse reactivateAccount(UUID accountId, String rawNote);

    /**
     * Takes a published course down and puts it on admin hold: status back to DRAFT, {@code published_at} cleared, hold set (V17)
     * with the note, which the provider's team sees. While the hold is set the provider cannot publish it again (409
     * COURSE_ON_ADMIN_HOLD). Applications and the course space stay (doc 16). Not PUBLISHED: 409 INVALID_COURSE_STATE.
     */
    AdminCourseResponse unpublishCourse(UUID courseId, String rawNote);

    /** Clears the hold. The course stays a DRAFT; the provider publishes it again itself. Not on hold: 409 COURSE_NOT_ON_HOLD. */
    AdminCourseResponse releaseCourseHold(UUID courseId, String rawNote);

    /** Replaces the body of a chat message with {@link #REMOVED_MESSAGE_BODY}. The row, its side, sender and time stay. */
    AdminMessageResponse removeMessage(UUID messageId, String rawNote);

    /**
     * Removes a picture (a logo, a cover, a course photo or a venue photo): the row is deleted and its files are queued for deletion
     * from the image storage. The provider can upload another one. 404 IMAGE_NOT_FOUND when it does not exist (a double click).
     */
    AdminImageResponse removeImage(UUID imageId, String rawNote);
}
