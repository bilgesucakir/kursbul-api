package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.admin.AdminReportDetail;
import com.kursbul.api.dto.admin.AdminReportDetail.CourseContext;
import com.kursbul.api.dto.admin.AdminReportDetail.ImageContext;
import com.kursbul.api.dto.admin.AdminReportDetail.MessageContext;
import com.kursbul.api.dto.admin.AdminReportDetail.MessageItem;
import com.kursbul.api.dto.admin.AdminReportDetail.ProviderContext;
import com.kursbul.api.dto.admin.AdminReportDetail.Target;
import com.kursbul.api.dto.admin.AdminReportItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.chat.ConversationEntity;
import com.kursbul.api.entity.chat.MessageEntity;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.image.ImageEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.review.ReportEntity;
import com.kursbul.api.entity.review.enums.ReportStatus;
import com.kursbul.api.entity.review.enums.ReportTargetType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.admin.AdminViews;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.chat.MessageRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.image.ImageRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.repository.review.ReportRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.admin.AdminModerationService;
import com.kursbul.api.service.admin.AdminReportService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.criteria.Predicate;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin side of reports (doc 21, doc 23): the queue, the detail with the context of the target, and closing a report as
 * resolved or dismissed. Closing does NOT act on the target; moderation actions are separate calls ({@link AdminModerationService}).
 * Viewing a report is written to the activity log (it can show message text).
 */
@Service
public class AdminReportServiceImpl implements AdminReportService {

    /** Messages shown before and after the reported one. */
    static final int WINDOW = 5;

    private final ReportRepository reports;
    private final AccountRepository accounts;
    private final MessageRepository messages;
    private final CourseRepository courses;
    private final ProviderRepository providers;
    private final ImageRepository images;
    private final ImageViews views;
    private final PublicVisibilityChecker visibility;
    private final AdminAudit audit;
    private final Clock clock;

    public AdminReportServiceImpl(ReportRepository reports, AccountRepository accounts, MessageRepository messages, CourseRepository courses,
                                  ProviderRepository providers, ImageRepository images, ImageViews views, PublicVisibilityChecker visibility, AdminAudit audit, Clock clock) {
        this.images = images;
        this.views = views;
        this.reports = reports;
        this.accounts = accounts;
        this.messages = messages;
        this.courses = courses;
        this.providers = providers;
        this.visibility = visibility;
        this.audit = audit;
        this.clock = clock;
    }

    /** The queue: OPEN reports first, oldest first; then the closed ones, oldest first. Filters are optional. */
    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminReportItem> list(ReportStatus status, ReportTargetType targetType, int page, int size) {
        Specification<ReportEntity> spec = (root, q, cb) -> {
            if (q != null && q.getResultType() != Long.class && q.getResultType() != long.class) {
                q.orderBy(cb.asc(cb.<Integer>selectCase().when(cb.equal(root.get("status"), ReportStatus.OPEN), 0).otherwise(1)),
                        cb.asc(root.get("createdAt")), cb.asc(root.get("id")));
            }
            List<Predicate> p = new ArrayList<>();
            if (status != null) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (targetType != null) {
                p.add(cb.equal(root.get("targetType"), targetType));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<ReportEntity> result = reports.findAll(spec, PageRequest.of(page, size));
        return PageResponse.of(result, r -> item(r));
    }

    @Override
    @Transactional
    public AdminReportDetail get(UUID reportId) {
        ReportEntity r = reports.findById(reportId).orElseThrow(AdminReportServiceImpl::notFound);
        audit.record(ActivityActions.ADMIN_REPORT_VIEWED, ActivityActions.TARGET_REPORT, reportId, null, null,
                AdminAudit.details(null, "targetType", r.getTargetType().name()));
        return new AdminReportDetail(r.getId(), r.getTargetType(), r.getTargetId(), r.getStatus(), r.getReason(), AdminViews.person(r.getReporterAccount()),
                r.getCreatedAt(), r.getResolvedAt(), AdminViews.person(r.getResolvedBy()), r.getResolutionNote(), target(r));
    }

    @Override
    @Transactional
    public AdminReportItem resolve(UUID reportId, String note) {
        return close(reportId, ReportStatus.RESOLVED, ActivityActions.ADMIN_REPORT_RESOLVED, note);
    }

    @Override
    @Transactional
    public AdminReportItem dismiss(UUID reportId, String note) {
        return close(reportId, ReportStatus.DISMISSED, ActivityActions.ADMIN_REPORT_DISMISSED, note);
    }

    private AdminReportItem close(UUID reportId, ReportStatus to, String action, String rawNote) {
        ReportEntity r = reports.findByIdForUpdate(reportId).orElseThrow(AdminReportServiceImpl::notFound);
        if (r.getStatus() != ReportStatus.OPEN) {
            throw new ApiException(HttpStatus.CONFLICT, "REPORT_NOT_OPEN", "This report is already closed.");
        }
        String note = AdminAudit.note(rawNote);
        r.setStatus(to);
        r.setResolvedBy(accounts.getReferenceById(Caller.accountId()));
        r.setResolvedAt(clock.instant());
        r.setResolutionNote(note);
        reports.saveAndFlush(r);
        // Ids and the target type only: the note stays in the report row, not in the log.
        audit.record(action, ActivityActions.TARGET_REPORT, reportId, null, null,
                AdminAudit.details(null, "targetType", r.getTargetType().name(), "targetId", r.getTargetId().toString()));
        return item(r);
    }

    // ---------------------------------------------------------------- views

    private AdminReportItem item(ReportEntity r) {
        return new AdminReportItem(r.getId(), r.getTargetType(), r.getTargetId(), r.getStatus(), r.getReason(), AdminViews.person(r.getReporterAccount()),
                r.getCreatedAt(), r.getResolvedAt());
    }

    private Target target(ReportEntity r) {
        return switch (r.getTargetType()) {
            case MESSAGE -> messages.findById(r.getTargetId()).map(this::messageTarget).orElse(gone());
            case COURSE -> courses.findById(r.getTargetId()).map(this::courseTarget).orElse(gone());
            case PROVIDER -> providers.findById(r.getTargetId()).map(this::providerTarget).orElse(gone());
            case IMAGE -> images.findById(r.getTargetId()).map(this::imageTarget).orElse(gone());
            case REVIEW -> gone(); // reviews do not exist (doc 21); a REVIEW report cannot be created
        };
    }

    private static Target gone() {
        return new Target(false, null, null, null, null);
    }

    private Target messageTarget(MessageEntity m) {
        ConversationEntity c = m.getConversation();
        List<MessageEntity> before = new ArrayList<>(messages.olderThan(c.getId(), m.getCreatedAt(), m.getId(), PageRequest.of(0, WINDOW)));
        Collections.reverse(before); // newest first in the query, oldest first in the answer
        List<MessageEntity> after = messages.newerThan(c.getId(), m.getCreatedAt(), m.getId(), PageRequest.of(0, WINDOW));
        Set<UUID> senderIds = new java.util.HashSet<>();
        for (MessageEntity x : concat(before, m, after)) {
            if (x.getSenderAccount() != null) {
                senderIds.add(x.getSenderAccount().getId());
            }
        }
        Map<UUID, String> names = new HashMap<>();
        for (AccountEntity a : accounts.findAllById(senderIds)) {
            names.put(a.getId(), a.getFirstName() + " " + a.getLastName());
        }
        MessageContext ctx = new MessageContext(c.getId(), c.getProvider().getId(), c.getProvider().getName(), AdminViews.person(c.getUserAccount()),
                messageItem(m, names), before.stream().map(x -> messageItem(x, names)).toList(), after.stream().map(x -> messageItem(x, names)).toList());
        return new Target(true, ctx, null, null, null);
    }

    private static List<MessageEntity> concat(List<MessageEntity> before, MessageEntity m, List<MessageEntity> after) {
        List<MessageEntity> all = new ArrayList<>(before);
        all.add(m);
        all.addAll(after);
        return all;
    }

    private static MessageItem messageItem(MessageEntity m, Map<UUID, String> names) {
        UUID sender = m.getSenderAccount() == null ? null : m.getSenderAccount().getId();
        return new MessageItem(m.getId(), m.getSenderSide(), sender, sender == null ? null : names.get(sender), m.getBody(), m.getCreatedAt());
    }

    private Target courseTarget(CourseEntity c) {
        ProviderEntity p = c.getProvider();
        return new Target(true, null, new CourseContext(c.getId(), c.getName(), c.getType(), c.getLessonFormat(), c.getStatus(),
                Boolean.TRUE.equals(c.getAcceptingApplications()), visibility.courseIsPublic(c.getId()), p.getId(), p.getName(),
                !Boolean.FALSE.equals(p.getActive())), null, null);
    }

    private Target providerTarget(ProviderEntity p) {
        return new Target(true, null, null, new ProviderContext(p.getId(), p.getName(), p.getProviderType(), !Boolean.FALSE.equals(p.getActive()),
                visibility.providerIsPublic(p.getId())), null);
    }

    private Target imageTarget(ImageEntity i) {
        ProviderEntity p = i.getProvider();
        return new Target(true, null, null, null, new ImageContext(i.getId(), i.getKind(), p.getId(), p.getName(),
                i.getCourse() == null ? null : i.getCourse().getId(), i.getLocation() == null ? null : i.getLocation().getId(),
                views.response(i), visibility.imageIsPublic(i.getId())));
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "REPORT_NOT_FOUND", "Report not found.");
    }
}
