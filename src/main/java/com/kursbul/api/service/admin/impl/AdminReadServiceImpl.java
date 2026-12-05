package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminActivityEntry;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.ActivityLogEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.admin.AdminViews;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.activitylog.ActivityLogRepository;
import com.kursbul.api.service.admin.AdminReadService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin read views (doc 11 "the admin sees everything", doc 23): the whole activity log, an account (found by exact email
 * or id) and a provider. Single views of an account or a provider are recorded in the activity log ("admin viewed ..."). Reading
 * the activity log itself is not (it would log its own reads without end).
 */
@Service
public class AdminReadServiceImpl implements AdminReadService {

    private final ActivityLogRepository log;
    private final AccountRepository accounts;
    private final AdminViews views;
    private final AdminAudit audit;

    public AdminReadServiceImpl(ActivityLogRepository log, AccountRepository accounts, AdminViews views, AdminAudit audit) {
        this.log = log;
        this.accounts = accounts;
        this.views = views;
        this.audit = audit;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminActivityEntry> activity(UUID providerId, UUID actorAccountId, UUID subjectAccountId, String targetType, UUID targetId,
                                                     String action, ActorKind actorKind, LocalDate from, LocalDate to, int page, int size) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "The start date is after the end date.");
        }
        String type = Text.trimToNull(targetType) == null ? null : targetType.trim().toUpperCase(Locale.ROOT);
        String act = Text.trimToNull(action) == null ? null : action.trim().toUpperCase(Locale.ROOT);
        Specification<ActivityLogEntity> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (providerId != null) {
                p.add(cb.equal(root.get("providerId"), providerId));
            }
            if (actorAccountId != null) {
                p.add(cb.equal(root.get("actorAccountId"), actorAccountId));
            }
            if (subjectAccountId != null) {
                p.add(cb.equal(root.get("subjectAccountId"), subjectAccountId));
            }
            if (type != null) {
                p.add(cb.equal(root.get("targetType"), type));
            }
            if (targetId != null) {
                p.add(cb.equal(root.get("targetId"), targetId));
            }
            if (act != null) {
                p.add(cb.equal(root.get("action"), act));
            }
            if (actorKind != null) {
                switch (actorKind) {
                    case MANAGER -> p.add(root.get("actorRole").in(ActorRole.OWNER, ActorRole.STAFF));
                    case USER -> p.add(cb.equal(root.get("actorRole"), ActorRole.USER));
                    case ADMIN -> p.add(cb.equal(root.get("actorRole"), ActorRole.ADMIN));
                    case SYSTEM -> p.add(cb.equal(root.get("actorRole"), ActorRole.SYSTEM));
                }
            }
            if (from != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("occurredAt"), StatsDays.startOf(from).toInstant()));
            }
            if (to != null) {
                p.add(cb.lessThan(root.get("occurredAt"), StatsDays.startOf(to.plusDays(1)).toInstant()));
            }
            return cb.and(p.toArray(new Predicate[0]));
        };
        Page<ActivityLogEntity> result = log.findAll(spec, PageRequest.of(page, size, Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"))));
        return PageResponse.of(result, AdminReadServiceImpl::entry);
    }

    private static AdminActivityEntry entry(ActivityLogEntity e) {
        return new AdminActivityEntry(e.getId(), e.getOccurredAt(), e.getActorAccountId(), e.getActorRole(), e.getProviderId(), e.getSubjectAccountId(),
                e.getAction(), e.getTargetType(), e.getTargetId(), e.getDetails());
    }

    /** Exact email only (no listing, no partial match). Logged, found or not; the email itself is never written to the log. */
    @Override
    @Transactional(noRollbackFor = ApiException.class) // the "not found" lookup is logged too
    public AdminAccountResponse lookupByEmail(String rawEmail) {
        String email = Text.normalizeEmail(rawEmail);
        AccountEntity a = email == null ? null : accounts.findByEmail(email).orElse(null);
        audit.record(ActivityActions.ADMIN_ACCOUNT_LOOKUP, ActivityActions.TARGET_ACCOUNT, a == null ? null : a.getId(), null, a == null ? null : a.getId(),
                Map.of("found", a != null));
        if (a == null) {
            throw AdminViews.accountNotFound();
        }
        return views.account(a.getId());
    }

    @Override
    @Transactional
    public AdminAccountResponse account(UUID accountId) {
        views.loadAccount(accountId);
        audit.record(ActivityActions.ADMIN_ACCOUNT_VIEWED, ActivityActions.TARGET_ACCOUNT, accountId, null, accountId, null);
        return views.account(accountId);
    }

    /** Not scoped to the provider's own history (providerId null), so the team does not see the admin's reading. */
    @Override
    @Transactional
    public AdminProviderResponse provider(UUID providerId) {
        ProviderEntity p = views.loadProvider(providerId);
        audit.record(ActivityActions.ADMIN_PROVIDER_VIEWED, ActivityActions.TARGET_PROVIDER, providerId, null, null, null);
        return views.provider(p);
    }
}
