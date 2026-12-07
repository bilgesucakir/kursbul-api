package com.kursbul.api.service.coursejoin.impl;

import com.kursbul.api.config.CourseJoinProperties;
import com.kursbul.api.dto.coursejoin.JoinCodeRequest;
import com.kursbul.api.dto.coursejoin.JoinCodeResponse;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.coursejoin.CourseJoinCodeEntity;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.coursejoin.CourseJoinCodeRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.coursejoin.CourseJoinCodeService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.coursejoin.JoinCodes;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The join code of a course (doc 31). The controller lets in the provider's managers only. The course is loaded together with the provider of
 * the path (another provider's course is a 404) and, for the writes, with a row lock so two members cannot create two codes. The code itself
 * never goes into the activity log.
 */
@Service
public class CourseJoinCodeServiceImpl implements CourseJoinCodeService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_TRIES = 20;

    private final CourseJoinCodeRepository codes;
    private final CourseRepository courses;
    private final AccountRepository accounts;
    private final ProviderAccess access;
    private final EntitlementService entitlements;
    private final ActivityLogService activity;
    private final CourseJoinProperties props;
    private final Clock clock;

    public CourseJoinCodeServiceImpl(CourseJoinCodeRepository codes, CourseRepository courses, AccountRepository accounts, ProviderAccess access,
                                     EntitlementService entitlements, ActivityLogService activity, CourseJoinProperties props, Clock clock) {
        this.codes = codes;
        this.courses = courses;
        this.accounts = accounts;
        this.access = access;
        this.entitlements = entitlements;
        this.activity = activity;
        this.props = props;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public JoinCodeResponse get(UUID providerId, UUID courseId) {
        access.load(providerId);
        CourseEntity course = courses.findByIdAndProvider_Id(courseId, providerId).orElseThrow(CourseJoinCodeServiceImpl::courseNotFound);
        if (course.getStatus() == CourseStatus.ARCHIVED) {
            throw codeNotFound(); // an archived course has no code
        }
        return toResponse(codes.findByCourse_Id(courseId).orElseThrow(CourseJoinCodeServiceImpl::codeNotFound));
    }

    @Override
    @Transactional
    public JoinCodeResponse put(UUID providerId, UUID courseId, JoinCodeRequest req) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        CourseEntity course = lockCourse(providerId, courseId);
        Instant now = clock.instant();
        if (!req.expiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "JOIN_CODE_EXPIRY_INVALID", "The end date of the code must be in the future.");
        }
        if (req.expiresAt().isAfter(now.plus(props.maxCodeValidity()))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "JOIN_CODE_EXPIRY_TOO_FAR",
                    "The end date of the code can be at most " + props.maxCodeValidity().toDays() + " days ahead.");
        }
        CourseJoinCodeEntity existing = codes.findByCourse_Id(courseId).orElse(null);
        if (existing == null) {
            CourseJoinCodeEntity c = new CourseJoinCodeEntity();
            c.setCourse(course);
            c.setCode(newCode());
            c.setExpiresAt(req.expiresAt());
            c.setEnabled(req.enabled() == null || req.enabled());
            c.setCreatedBy(accounts.getReferenceById(Caller.accountId()));
            codes.saveAndFlush(c);
            log(providerId, courseId, ActivityActions.COURSE_JOIN_CODE_CREATED, Map.of("enabled", c.isEnabled()));
            return toResponse(c);
        }
        List<String> changed = new ArrayList<>();
        if (!req.expiresAt().equals(existing.getExpiresAt())) {
            existing.setExpiresAt(req.expiresAt());
            changed.add("expiresAt");
        }
        if (req.enabled() != null && req.enabled() != existing.isEnabled()) {
            existing.setEnabled(req.enabled());
            changed.add("enabled");
        }
        codes.saveAndFlush(existing);
        log(providerId, courseId, ActivityActions.COURSE_JOIN_CODE_UPDATED, Map.of("fields", changed));
        return toResponse(existing);
    }

    @Override
    @Transactional
    public JoinCodeResponse renew(UUID providerId, UUID courseId) {
        access.load(providerId);
        entitlements.require(providerId, FeatureKey.STUDENT_MANAGEMENT);
        lockCourse(providerId, courseId);
        CourseJoinCodeEntity c = codes.findByCourse_Id(courseId).orElseThrow(CourseJoinCodeServiceImpl::codeNotFound);
        c.setCode(newCode());
        codes.saveAndFlush(c);
        log(providerId, courseId, ActivityActions.COURSE_JOIN_CODE_RENEWED, Map.of());
        return toResponse(c);
    }

    // ---------------------------------------------------------------- helpers

    private CourseEntity lockCourse(UUID providerId, UUID courseId) {
        CourseEntity course = courses.findOfProviderForUpdate(courseId, providerId).orElseThrow(CourseJoinCodeServiceImpl::courseNotFound);
        if (course.getStatus() == CourseStatus.ARCHIVED) {
            throw new ApiException(HttpStatus.CONFLICT, "COURSE_ARCHIVED", "An archived course has no join code.");
        }
        return course;
    }

    /** A random code that no course has. The unique index is the last guard; 31^8 codes make a second try very rare. */
    private String newCode() {
        for (int i = 0; i < MAX_TRIES; i++) {
            String code = JoinCodes.generate(RANDOM);
            if (!codes.existsByCode(code)) {
                return code;
            }
        }
        throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "JOIN_CODE_UNAVAILABLE", "A code could not be made now. Try again.", 5L);
    }

    private JoinCodeResponse toResponse(CourseJoinCodeEntity c) {
        boolean usable = c.isEnabled() && c.getExpiresAt().isAfter(clock.instant());
        return new JoinCodeResponse(c.getCode(), c.getExpiresAt(), c.isEnabled(), usable, c.getCreatedAt(), c.getUpdatedAt());
    }

    private void log(UUID providerId, UUID courseId, String action, Map<String, Object> details) {
        activity.record(Caller.accountId(), access.actorRole(providerId), providerId, null, action, ActivityActions.TARGET_COURSE, courseId, details);
    }

    private static ApiException courseNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
    }

    private static ApiException codeNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "JOIN_CODE_NOT_FOUND", "This course has no join code.");
    }
}
