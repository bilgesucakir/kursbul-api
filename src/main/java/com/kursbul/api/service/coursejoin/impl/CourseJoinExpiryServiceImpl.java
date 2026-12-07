package com.kursbul.api.service.coursejoin.impl;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.config.RetentionProperties;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import com.kursbul.api.repository.coursejoin.CourseJoinRepository;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.coursejoin.CourseJoinExpiryService;
import com.kursbul.api.service.coursejoin.support.CourseJoinNotifier;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** See {@link CourseJoinExpiryService}. Safe on several instances: the rows are locked by the status change, a second run finds nothing left. */
@Service
public class CourseJoinExpiryServiceImpl implements CourseJoinExpiryService {

    private final CourseJoinRepository joins;
    private final CourseJoinNotifier notifier;
    private final ActivityLogService activity;
    private final CourseJoinProperties props;
    private final RetentionProperties retention;

    public CourseJoinExpiryServiceImpl(CourseJoinRepository joins, CourseJoinNotifier notifier, ActivityLogService activity, CourseJoinProperties props,
                                       RetentionProperties retention) {
        this.joins = joins;
        this.notifier = notifier;
        this.activity = activity;
        this.props = props;
        this.retention = retention;
    }

    @Override
    @Transactional
    public int expireDue(Instant now) {
        List<CourseJoinEntity> due = joins.findExpirable(now.minus(props.pendingTtl()), PageRequest.of(0, props.expiryBatchSize()));
        for (CourseJoinEntity j : due) {
            j.setStatus(CourseJoinStatus.EXPIRED);
            j.setDecidedAt(now);
            joins.save(j);
            UUID providerId = j.getCourse().getProvider().getId();
            activity.record(null, ActorRole.SYSTEM, providerId, j.getAccount().getId(), ActivityActions.COURSE_JOIN_EXPIRED,
                    ActivityActions.TARGET_COURSE_JOIN, j.getId(), Map.of("courseId", j.getCourse().getId()));
            notifier.decided(j, providerId);
        }
        joins.flush();
        return due.size();
    }

    @Override
    @Transactional
    public int deleteOldEnded(Instant now) {
        Instant cutoff = now.atZone(ZoneId.of("Europe/Istanbul")).minus(retention.endedApplications()).toInstant();
        return joins.deleteEndedBefore(EnumSet.of(CourseJoinStatus.REJECTED, CourseJoinStatus.WITHDRAWN, CourseJoinStatus.EXPIRED), cutoff);
    }
}
