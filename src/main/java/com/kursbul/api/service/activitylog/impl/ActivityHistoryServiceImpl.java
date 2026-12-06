package com.kursbul.api.service.activitylog.impl;

import com.kursbul.api.dto.activitylog.ActivityEntryResponse;
import com.kursbul.api.dto.activitylog.ActivityEntryResponse.Actor;
import com.kursbul.api.dto.activitylog.ActorKind;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.activitylog.ActivityLogEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.activitylog.ActivityLogRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityHistoryService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.activitylog.ActivityActions;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The history a provider sees (doc 11 "Who sees what", doc 22): only entries whose {@code provider_id} is this provider, so
 * only its own targets. The controller lets in OWNER and STAFF; users never see the log and an admin has no provider route
 * (the admin view is a later step).
 * <ul>
 *   <li><b>OWNER</b>: every entry of the provider, except the chat and report entries (a message thread is not team history).</li>
 *   <li><b>STAFF</b>: "course and application history" only: targets COURSE, APPLICATION, ANNOUNCEMENT and COURSE_EVENT.</li>
 * </ul>
 * A {@code targetId} must belong to the provider (its course, application, location, itself, or something its log already
 * mentions); anything else is a 404 {@code TARGET_NOT_FOUND}, the same for a foreign and an unknown id.
 */
@Service
public class ActivityHistoryServiceImpl implements ActivityHistoryService {

    static final Set<String> STAFF_TARGETS = Set.of(ActivityActions.TARGET_COURSE, ActivityActions.TARGET_APPLICATION,
            ActivityActions.TARGET_ANNOUNCEMENT, ActivityActions.TARGET_EVENT);
    static final Set<String> HIDDEN_FROM_PROVIDER = Set.of(ActivityActions.TARGET_CONVERSATION, ActivityActions.TARGET_MESSAGE,
            ActivityActions.TARGET_REPORT, ActivityActions.TARGET_ACCOUNT);
    private static final Set<String> KNOWN_TARGETS = Set.of(ActivityActions.TARGET_PROVIDER, ActivityActions.TARGET_LOCATION,
            ActivityActions.TARGET_COURSE, ActivityActions.TARGET_INVITATION, ActivityActions.TARGET_MEMBER, ActivityActions.TARGET_APPLICATION,
            ActivityActions.TARGET_ANNOUNCEMENT, ActivityActions.TARGET_EVENT, ActivityActions.TARGET_IMAGE);

    private final ActivityLogRepository log;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final NamedParameterJdbcTemplate jdbc;

    public ActivityHistoryServiceImpl(ActivityLogRepository log, AccountRepository accounts, ProviderAccess access, NamedParameterJdbcTemplate jdbc) {
        this.log = log;
        this.accounts = accounts;
        this.access = access;
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ActivityEntryResponse> history(UUID providerId, String targetType, UUID targetId, ActorKind actorKind, LocalDate from,
                                                       LocalDate to, int page, int size) {
        access.load(providerId);
        boolean owner = access.roleOf(providerId, Caller.accountId()).orElse(null) == ProviderMemberRole.OWNER;
        String type = targetType == null || targetType.isBlank() ? null : targetType.trim().toUpperCase(java.util.Locale.ROOT);
        if (type != null && !KNOWN_TARGETS.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TARGET_TYPE", "Unknown target type.");
        }
        if (from != null && to != null && to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "The start date is after the end date.");
        }
        if (targetId != null && !belongsToProvider(providerId, targetId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "TARGET_NOT_FOUND", "Target not found.");
        }
        Specification<ActivityLogEntity> spec = (root, q, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("providerId"), providerId));
            if (owner) {
                p.add(cb.or(cb.isNull(root.get("targetType")), cb.not(root.get("targetType").in(HIDDEN_FROM_PROVIDER))));
            } else {
                p.add(root.get("targetType").in(STAFF_TARGETS));
            }
            if (type != null) {
                p.add(cb.equal(root.get("targetType"), type));
            }
            if (targetId != null) {
                p.add(cb.equal(root.get("targetId"), targetId));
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

        // One query for the names of the managers on this page.
        Set<UUID> managerIds = result.getContent().stream()
                .filter(e -> e.getActorRole() == ActorRole.OWNER || e.getActorRole() == ActorRole.STAFF)
                .map(ActivityLogEntity::getActorAccountId).filter(java.util.Objects::nonNull).collect(Collectors.toSet());
        Map<UUID, String> names = new HashMap<>();
        for (AccountEntity a : accounts.findAllById(managerIds)) {
            names.put(a.getId(), a.getFirstName() + " " + a.getLastName());
        }
        return PageResponse.of(result, e -> toResponse(e, names));
    }

    private static ActivityEntryResponse toResponse(ActivityLogEntity e, Map<UUID, String> names) {
        Actor actor = switch (e.getActorRole()) {
            case OWNER, STAFF -> new Actor(ActorKind.MANAGER, e.getActorRole().name(), e.getActorAccountId() == null ? null : names.get(e.getActorAccountId()));
            case USER -> new Actor(ActorKind.USER, null, null);
            case ADMIN -> new Actor(ActorKind.ADMIN, null, null);
            case SYSTEM -> new Actor(ActorKind.SYSTEM, null, null);
        };
        return new ActivityEntryResponse(e.getOccurredAt(), actor, e.getAction(), e.getTargetType(), e.getTargetId(), e.getDetails());
    }

    /** Is the id one of this provider's things? (Also true for ids that only its log still mentions, such as a deleted course.) */
    private boolean belongsToProvider(UUID providerId, UUID targetId) {
        MapSqlParameterSource p = new MapSqlParameterSource("provider", providerId).addValue("target", targetId);
        Boolean found = jdbc.queryForObject("select exists (select 1 from activity_log where provider_id = :provider and target_id = :target) "
                + "or exists (select 1 from course where id = :target and provider_id = :provider) "
                + "or exists (select 1 from application a join course c on c.id = a.course_id where a.id = :target and c.provider_id = :provider) "
                + "or exists (select 1 from location where id = :target and provider_id = :provider) "
                + "or cast(:target as uuid) = cast(:provider as uuid)", p, Boolean.class);
        return Boolean.TRUE.equals(found);
    }
}
