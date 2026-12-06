package com.kursbul.api.service.report.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.report.CreateReportRequest;
import com.kursbul.api.dto.report.ReportResponse;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.review.ReportEntity;
import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.repository.review.ReportRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.report.ReportService;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reports (doc 21): create and list the reporter's own. Handling them (the admin queue) is API step 9. A reporter can
 * only report what they can see: a message of a thread they are part of, or a public course or provider, or a public picture (doc 25). Anything else
 * answers 404, exactly like an id that does not exist. The text of a reported message is not copied anywhere.
 */
@Service
public class ReportServiceImpl implements ReportService {

    private static final Duration DAY = Duration.ofHours(24);

    private final ReportRepository reports;
    private final MessageRepository messages;
    private final AccountRepository accounts;
    private final PublicVisibilityChecker visibility;
    private final ActivityLogService activity;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties limits;

    public ReportServiceImpl(ReportRepository reports, MessageRepository messages, AccountRepository accounts, PublicVisibilityChecker visibility,
                             ActivityLogService activity, RateLimiter rateLimiter, RateLimitProperties limits) {
        this.reports = reports;
        this.messages = messages;
        this.accounts = accounts;
        this.visibility = visibility;
        this.activity = activity;
        this.rateLimiter = rateLimiter;
        this.limits = limits;
    }

    @Override
    @Transactional
    public ReportResponse create(UUID accountId, CreateReportRequest req) {
        ReportTargetType type = req.targetType();
        if (type == ReportTargetType.REVIEW) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_TARGET_NOT_SUPPORTED", "Reviews do not exist yet, so they cannot be reported.");
        }
        String reason = req.reason().trim();
        if (reason.isEmpty() || reason.length() > 500) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The reason must have 1 to 500 characters.");
        }
        UUID targetId = req.targetId();
        switch (type) {
            case MESSAGE -> {
                if (!messages.isReadableBy(targetId, accountId)) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "MESSAGE_NOT_FOUND", "Message not found.");
                }
            }
            case COURSE -> {
                if (!visibility.courseIsPublic(targetId)) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
                }
            }
            case PROVIDER -> {
                if (!visibility.providerIsPublic(targetId)) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found.");
                }
            }
            case IMAGE -> {
                if (!visibility.imageIsPublic(targetId)) {
                    throw new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Picture not found.");
                }
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "REPORT_TARGET_NOT_SUPPORTED", "This kind of report is not supported.");
        }
        if (reports.existsByReporterAccount_IdAndTargetTypeAndTargetIdAndStatus(accountId, type, targetId, ReportStatus.OPEN)) {
            throw alreadyReported();
        }
        rateLimiter.check("report-create-day", accountId.toString(), limits.reportsPerAccountPerDay(), DAY);

        ReportEntity r = new ReportEntity();
        r.setReporterAccount(accounts.getReferenceById(accountId));
        r.setTargetType(type);
        r.setTargetId(targetId);
        r.setReason(reason);
        r.setStatus(ReportStatus.OPEN);
        try {
            reports.saveAndFlush(r);
        } catch (DataIntegrityViolationException e) {
            throw alreadyReported(); // two requests raced past the check: the unique index of open reports caught the second
        }
        // The target type only: never the reason, never the text of a message (doc 11).
        activity.record(accountId, Caller.isAdmin() ? ActorRole.ADMIN : ActorRole.USER, null, accountId, ActivityActions.REPORT_CREATED,
                ActivityActions.TARGET_REPORT, r.getId(), Map.of("targetType", type.name()));
        return response(r);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ReportResponse> list(UUID accountId, int page, int size) {
        return PageResponse.of(reports.findByReporterAccount_Id(accountId,
                PageRequest.of(page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")))), ReportServiceImpl::response);
    }

    private static ApiException alreadyReported() {
        return new ApiException(HttpStatus.CONFLICT, "ALREADY_REPORTED", "You have already reported this and it is still open.");
    }

    private static ReportResponse response(ReportEntity r) {
        return new ReportResponse(r.getId(), r.getTargetType(), r.getStatus(), r.getCreatedAt());
    }
}
