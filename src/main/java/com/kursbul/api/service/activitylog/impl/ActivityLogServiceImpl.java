package com.kursbul.api.service.activitylog.impl;

import com.kursbul.api.entity.activitylog.ActivityLogEntity;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.repository.activitylog.ActivityLogRepository;
import com.kursbul.api.service.activitylog.ActivityLogService;
import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the append-only activity log (doc 11, doc 12 section 14). Always joins the caller's transaction
 * ({@code MANDATORY}), so an entry exists exactly when its change was committed.
 * <p>{@code details} must never hold personal values (names, emails, phones, health data, tokens): field names, ids
 * and enum values only. Reusable by every later step.
 */
@Service
public class ActivityLogServiceImpl implements ActivityLogService {

    private final ActivityLogRepository log;
    private final Clock clock;

    public ActivityLogServiceImpl(ActivityLogRepository log, Clock clock) {
        this.log = log;
        this.clock = clock;
    }

    /**
     * @param actorAccountId   who did it (null = system)
     * @param providerId       the provider whose log this belongs to (null = no provider scope)
     * @param subjectAccountId the account the entry is about, so it is deleted with that account (null = none)
     */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(UUID actorAccountId, ActorRole actorRole, UUID providerId, UUID subjectAccountId,
                       String action, String targetType, UUID targetId, Map<String, Object> details) {
        ActivityLogEntity entry = new ActivityLogEntity();
        entry.setOccurredAt(clock.instant());
        entry.setActorAccountId(actorAccountId);
        entry.setActorRole(actorRole);
        entry.setProviderId(providerId);
        entry.setSubjectAccountId(subjectAccountId);
        entry.setAction(action);
        entry.setTargetType(targetType);
        entry.setTargetId(targetId);
        entry.setDetails(details == null || details.isEmpty() ? null : details);
        log.save(entry);
    }
}
