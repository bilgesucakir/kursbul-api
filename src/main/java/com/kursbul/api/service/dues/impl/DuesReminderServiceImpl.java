package com.kursbul.api.service.dues.impl;

import static com.kursbul.api.util.application.ApplicationSupport.bad;

import com.kursbul.api.dto.dues.DuesReminderRequest;
import com.kursbul.api.dto.dues.DuesReminderResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.dues.DuesMapper;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.dues.DuesReminderService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.dues.DuesRules;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The payment reminder setting of a course (doc 33 section 17). The days are written with a query that leaves the course version alone, so a course
 * edit that is open in the web does not turn stale when the reminder changes on the dues page.
 */
@Service
public class DuesReminderServiceImpl implements DuesReminderService {

    private final CourseRepository courses;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final DuesMapper mapper;
    private final ActivityLogService activity;

    public DuesReminderServiceImpl(CourseRepository courses, ProviderAccess access, EntitlementService entitlements, DuesMapper mapper,
                                   ActivityLogService activity) {
        this.courses = courses;
        this.access = access;
        this.entitlements = entitlements;
        this.mapper = mapper;
        this.activity = activity;
    }

    @Override
    @Transactional(readOnly = true)
    public DuesReminderResponse get(UUID providerId, UUID courseId) {
        access.load(providerId);
        return mapper.reminder(find(providerId, courseId));
    }

    @Override
    @Transactional
    public DuesReminderResponse put(UUID providerId, UUID courseId, DuesReminderRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = find(providerId, courseId);
        if (!DuesRules.hasDues(course) || course.getBillingPeriod() != BillingPeriod.MONTHLY) {
            throw bad("DUES_REMINDER_MONTHLY_ONLY", "Payment reminders exist for courses with a monthly aidat only.");
        }
        if (req.startDay() > req.endDay()) {
            throw bad("VALIDATION_FAILED", "startDay must not be after endDay.");
        }
        courses.setDuesReminder(courseId, req.startDay().shortValue(), req.endDay().shortValue());
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("startDay", req.startDay());
        details.put("endDay", req.endDay());
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_REMINDER_SET, ActivityActions.TARGET_COURSE,
                courseId, details);
        return DuesReminderResponse.of(req.startDay(), req.endDay());
    }

    @Override
    @Transactional
    public void delete(UUID providerId, UUID courseId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.DUES);
        CourseEntity course = find(providerId, courseId);
        if (course.getDuesReminderStartDay() == null) {
            return; // already off
        }
        courses.setDuesReminder(courseId, null, null);
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, ActivityActions.DUES_REMINDER_CLEARED,
                ActivityActions.TARGET_COURSE, courseId, Map.of("reason", "TURNED_OFF"));
    }

    private CourseEntity find(UUID providerId, UUID courseId) {
        return courses.findByIdAndProvider_Id(courseId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
    }
}
