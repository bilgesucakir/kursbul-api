package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminCourseResponse;
import com.kursbul.api.dto.admin.AdminImageResponse;
import com.kursbul.api.dto.admin.AdminMessageResponse;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.chat.MessageEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.image.ImageEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.admin.AdminViews;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.image.ImageRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.admin.AdminModerationService;
import com.kursbul.api.service.admin.AdminReportService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.auth.SessionService;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Clock;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The moderation actions of the admin (doc 23). Each one changes one thing, writes one activity-log entry in the same
 * transaction, and answers 409 when there is nothing to change (so a double click is visible, not silent).
 * A report is closed separately ({@link AdminReportService}); closing never triggers any of these.
 */
@Service
public class AdminModerationServiceImpl implements AdminModerationService {

    /** The body that replaces a removed message. The row stays, so threads, read marks and reports keep working. */
    public static final String REMOVED_MESSAGE_BODY = "[removed by admin]";

    private final ProviderRepository providers;
    private final AccountRepository accounts;
    private final CourseRepository courses;
    private final MessageRepository messages;
    private final ImageRepository images;
    private final SessionService sessions;
    private final AdminViews views;
    private final AdminAudit audit;
    private final Clock clock;

    public AdminModerationServiceImpl(ProviderRepository providers, AccountRepository accounts, CourseRepository courses, MessageRepository messages,
                                      ImageRepository images, SessionService sessions, AdminViews views, AdminAudit audit, Clock clock) {
        this.clock = clock;
        this.providers = providers;
        this.accounts = accounts;
        this.courses = courses;
        this.messages = messages;
        this.images = images;
        this.sessions = sessions;
        this.views = views;
        this.audit = audit;
    }

    // ---------------------------------------------------------------- provider switch

    /** Hides the provider and its courses from the public and stops sending in its chat threads (doc 18, doc 21). Reading stays. */
    @Override
    @Transactional
    public AdminProviderResponse deactivateProvider(UUID providerId, String rawNote) {
        return switchProvider(providerId, false, rawNote);
    }

    @Override
    @Transactional
    public AdminProviderResponse activateProvider(UUID providerId, String rawNote) {
        return switchProvider(providerId, true, rawNote);
    }

    private AdminProviderResponse switchProvider(UUID providerId, boolean active, String rawNote) {
        ProviderEntity p = providers.findByIdForUpdate(providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
        if (!Boolean.FALSE.equals(p.getActive()) == active) {
            throw new ApiException(HttpStatus.CONFLICT, active ? "PROVIDER_ALREADY_ACTIVE" : "PROVIDER_ALREADY_INACTIVE",
                    active ? "The provider is already active." : "The provider is already inactive.");
        }
        p.setActive(active);
        providers.saveAndFlush(p);
        // Scoped to the provider: its team sees "an admin switched it" in its history, with the note, so write the note for them.
        audit.record(active ? ActivityActions.ADMIN_PROVIDER_ACTIVATED : ActivityActions.ADMIN_PROVIDER_DEACTIVATED, ActivityActions.TARGET_PROVIDER,
                providerId, providerId, null, AdminAudit.details(AdminAudit.note(rawNote)));
        return views.provider(p);
    }

    // ---------------------------------------------------------------- account suspension

    /**
     * Suspends an account: status DISABLED, every refresh token revoked and the token version bumped, so the person is logged out at
     * once and login answers 403 ACCOUNT_DISABLED (doc 13). An admin account (also the caller's own) cannot be suspended.
     */
    @Override
    @Transactional
    public AdminAccountResponse suspendAccount(UUID accountId, String rawNote) {
        AccountEntity a = views.loadAccount(accountId);
        if (a.getAccountType() == AccountType.ADMIN || accountId.equals(Caller.accountId())) {
            throw new ApiException(HttpStatus.CONFLICT, "ADMIN_ACCOUNT_PROTECTED", "An admin account cannot be suspended.");
        }
        if (a.getStatus() != AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_ALREADY_SUSPENDED", "The account is already suspended.");
        }
        a.setStatus(AccountStatus.DISABLED);
        accounts.saveAndFlush(a);
        sessions.revokeAll(accountId);
        audit.record(ActivityActions.ADMIN_ACCOUNT_SUSPENDED, ActivityActions.TARGET_ACCOUNT, accountId, null, accountId,
                AdminAudit.details(AdminAudit.note(rawNote)));
        return views.account(accountId);
    }

    @Override
    @Transactional
    public AdminAccountResponse reactivateAccount(UUID accountId, String rawNote) {
        AccountEntity a = views.loadAccount(accountId);
        if (a.getStatus() == AccountStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "ACCOUNT_NOT_SUSPENDED", "The account is not suspended.");
        }
        a.setStatus(AccountStatus.ACTIVE);
        accounts.saveAndFlush(a);
        audit.record(ActivityActions.ADMIN_ACCOUNT_REACTIVATED, ActivityActions.TARGET_ACCOUNT, accountId, null, accountId,
                AdminAudit.details(AdminAudit.note(rawNote)));
        return views.account(accountId);
    }

    // ---------------------------------------------------------------- course and message

    /**
     * Takes a published course down and puts it on admin hold: status back to DRAFT, {@code published_at} cleared, hold set (V17)
     * with the note, which the provider's team sees. While the hold is set the provider cannot publish it again (409
     * COURSE_ON_ADMIN_HOLD). Applications and the course space stay (doc 16). Not PUBLISHED: 409 INVALID_COURSE_STATE.
     */
    @Override
    @Transactional
    public AdminCourseResponse unpublishCourse(UUID courseId, String rawNote) {
        CourseEntity c = courses.findById(courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        if (c.getStatus() != CourseStatus.PUBLISHED) {
            throw new ApiException(HttpStatus.CONFLICT, "INVALID_COURSE_STATE", "Only a published course can be unpublished.");
        }
        String note = AdminAudit.note(rawNote);
        c.setStatus(CourseStatus.DRAFT);
        c.setPublishedAt(null);
        c.setAdminHoldAt(clock.instant());
        c.setAdminHoldNote(note);
        courses.saveAndFlush(c);
        UUID providerId = c.getProvider().getId();
        audit.record(ActivityActions.ADMIN_COURSE_UNPUBLISHED, ActivityActions.TARGET_COURSE, courseId, providerId, null, AdminAudit.details(note));
        return new AdminCourseResponse(c.getId(), providerId, c.getName(), c.getStatus(), true);
    }

    /** Clears the hold. The course stays a DRAFT; the provider publishes it again itself. Not on hold: 409 COURSE_NOT_ON_HOLD. */
    @Override
    @Transactional
    public AdminCourseResponse releaseCourseHold(UUID courseId, String rawNote) {
        CourseEntity c = courses.findById(courseId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        if (c.getAdminHoldAt() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_NOT_ON_HOLD", "The course is not on admin hold.");
        }
        c.setAdminHoldAt(null);
        c.setAdminHoldNote(null);
        courses.saveAndFlush(c);
        UUID providerId = c.getProvider().getId();
        audit.record(ActivityActions.ADMIN_COURSE_HOLD_RELEASED, ActivityActions.TARGET_COURSE, courseId, providerId, null, AdminAudit.details(AdminAudit.note(rawNote)));
        return new AdminCourseResponse(c.getId(), providerId, c.getName(), c.getStatus(), false);
    }

    /** Replaces the body of a chat message with {@link #REMOVED_MESSAGE_BODY}. The row, its side, sender and time stay. */
    @Override
    @Transactional
    public AdminMessageResponse removeMessage(UUID messageId, String rawNote) {
        MessageEntity m = messages.findById(messageId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "Message not found."));
        if (m.getKind() == com.kursbul.api.entity.chat.enums.MessageKind.APPLICATION_EVENT) {
            throw new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "Message not found."); // a step line has no text to remove
        }
        if (REMOVED_MESSAGE_BODY.equals(m.getBody())) {
            throw new ApiException(HttpStatus.CONFLICT, "MESSAGE_ALREADY_REMOVED", "The message is already removed.");
        }
        m.setBody(REMOVED_MESSAGE_BODY);
        messages.saveAndFlush(m);
        // Never the old text. Subject = the thread's user, so the entry goes with that account's deletion.
        audit.record(ActivityActions.ADMIN_MESSAGE_REMOVED, ActivityActions.TARGET_MESSAGE, messageId, m.getConversation().getProvider().getId(),
                m.getConversation().getUserAccount().getId(), AdminAudit.details(AdminAudit.note(rawNote)));
        return new AdminMessageResponse(m.getId(), m.getConversation().getId(), m.getBody());
    }

    /** Deletes the picture row (the database trigger queues its files for deletion) and writes the log entry in the provider's history, with the note. */
    @Override
    @Transactional
    public AdminImageResponse removeImage(UUID imageId, String rawNote) {
        ImageEntity i = images.findById(imageId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Picture not found."));
        UUID providerId = i.getProvider().getId();
        AdminImageResponse answer = new AdminImageResponse(i.getId(), i.getKind(), providerId);
        images.delete(i);
        images.flush();
        // Ids and the kind only (and the note). Scoped to the provider: its team sees "an admin removed a picture".
        audit.record(ActivityActions.ADMIN_IMAGE_REMOVED, ActivityActions.TARGET_IMAGE, imageId, providerId, null,
                AdminAudit.details(AdminAudit.note(rawNote), "kind", answer.kind().name()));
        return answer;
    }
}
