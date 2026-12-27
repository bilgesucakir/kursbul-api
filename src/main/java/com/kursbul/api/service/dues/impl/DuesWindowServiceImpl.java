package com.kursbul.api.service.dues.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.dues.DuesWindowRequest;
import com.kursbul.api.dto.dues.DuesWindowResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.dues.DuesWindowService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The payment dates of a one-time course (doc 33 section 18). Written with a query that leaves the course version alone, as the reminder days are. */
@Service
public class DuesWindowServiceImpl implements DuesWindowService {

    private static final LocalDate EARLIEST = LocalDate.of(2000, 1, 1);
    private static final int YEARS_AHEAD = 2;

    private final CourseRepository courses;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final ActivityLogService activity;
    private final Clock clock;

    public DuesWindowServiceImpl(CourseRepository courses, ProviderAccess access, EntitlementService entitlements, ActivityLogService activity,
                                 Clock clock) {
        this.courses = courses;
        this.access = access;
        this.entitlements = entitlements;
        this.activity = activity;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public DuesWindowResponse get(UUID providerId, UUID courseId) {
        access.load(providerId);
        return DuesWindowResponse.of(find(providerId, courseId));
    }

    @Override
    @Transactional
    public DuesWindowResponse put(UUID providerId, UUID courseId, DuesWindowRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = find(providerId, courseId);
        if (!DuesRules.hasDues(course) || course.getBillingPeriod() != BillingPeriod.ONE_TIME) {
            throw bad("DUES_WINDOW_ONE_TIME_ONLY", "Payment dates exist for courses with a one-time fee only.");
        }
        LocalDate latest = StatsDays.today(clock).plusYears(YEARS_AHEAD);
        if (req.startDate().isAfter(req.endDate()) || req.startDate().isBefore(EARLIEST) || req.endDate().isAfter(latest)) {
            throw bad("VALIDATION_FAILED", "startDate must not be after endDate; both from 2000 up to two years ahead.");
        }
        courses.setDuesWindow(courseId, req.startDate(), req.endDate());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("startDate", req.startDate().toString());
        details.put("endDate", req.endDate().toString());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_WINDOW_SET, ActivityActions.TARGET_COURSE,
                courseId, details);
        return new DuesWindowResponse(true, req.startDate(), req.endDate());
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID courseId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = find(providerId, courseId);
        if (course.getDuesWindowStart() == null) {
            return; // already removed
        }
        courses.setDuesWindow(courseId, null, null);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_WINDOW_CLEARED,
                ActivityActions.TARGET_COURSE, courseId, Map.of("reason", "TURNED_OFF"));
    }

    private CourseEntity find(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }
}
