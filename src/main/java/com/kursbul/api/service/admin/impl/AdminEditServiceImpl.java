package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.account.AccountResponse;
import com.kursbul.api.dto.account.UpdateProfileRequest;
import com.kursbul.api.dto.admin.AdminAccountResponse;
import com.kursbul.api.dto.admin.AdminEditRequest;
import com.kursbul.api.dto.admin.AdminPlanRequest;
import com.kursbul.api.dto.admin.AdminProviderResponse;
import com.kursbul.api.dto.admin.AdminTransitStopsRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import com.kursbul.api.dto.course.CourseRequest;
import com.kursbul.api.dto.course.CourseResponse;
import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.dto.course.ScheduleSlotRequest;
import com.kursbul.api.dto.location.LocationRequest;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.provider.KeyPersonRequest;
import com.kursbul.api.dto.provider.ProviderRequest;
import com.kursbul.api.dto.provider.ProviderResponse;
import com.kursbul.api.entity.account.AccountEntity;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.plan.PlanEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.admin.AdminViews;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.membership.ProviderMembershipRepository;
import com.kursbul.api.repository.plan.PlanRepository;
import com.kursbul.api.service.account.AccountService;
import com.kursbul.api.service.admin.AdminEditService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.admin.support.AdminPatcher;
import com.kursbul.api.service.course.CourseService;
import com.kursbul.api.service.location.LocationService;
import com.kursbul.api.service.provider.ProviderService;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.provider.WorkingHoursRules;
import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin edits and the hand plan switch (doc 23 section 6). An edit reads the object through the owner's service, writes it as the
 * owner's request, lays the admin's changes over it ({@link AdminPatcher}) and saves it through the owner's service, so every rule of
 * doc 13 / 15 / 16 applies unchanged. That service writes its usual entry ({@code COURSE_UPDATED} ...) with actor role ADMIN; this class
 * adds {@code ADMIN_EDITED} with the changed field names and the note, in the same transaction.
 */
@Service
public class AdminEditServiceImpl implements AdminEditService {

    /** {@code version} is the body's, never part of the changes. */
    private static final Set<String> NOT_IN_CHANGES = Set.of("version");
    private static final Set<String> SWITCHABLE_PLANS = Set.of("STARTER", "PRO");

    private final AccountService accounts;
    private final ProviderService providers;
    private final LocationService locations;
    private final CourseService courses;
    private final CourseRepository courseRows;
    private final ProviderMembershipRepository memberships;
    private final PlanRepository plans;
    private final AdminPatcher patcher;
    private final AdminViews views;
    private final AdminAudit audit;
    private final Clock clock;

    public AdminEditServiceImpl(AccountService accounts, ProviderService providers, LocationService locations, CourseService courses,
                                CourseRepository courseRows, ProviderMembershipRepository memberships, PlanRepository plans, AdminPatcher patcher,
                                AdminViews views, AdminAudit audit, Clock clock) {
        this.accounts = accounts;
        this.providers = providers;
        this.locations = locations;
        this.courses = courses;
        this.courseRows = courseRows;
        this.memberships = memberships;
        this.plans = plans;
        this.patcher = patcher;
        this.views = views;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- account

    @Override
    @Transactional
    public AdminAccountResponse editAccount(UUID accountId, AdminEditRequest request) {
        AccountEntity a = views.loadAccount(accountId);
        if (a.getAccountType() == AccountType.ADMIN) {
            throw new ApiException(HttpStatus.CONFLICT, "ADMIN_ACCOUNT_PROTECTED", "An admin account is not edited here.");
        }
        AccountResponse cur = accounts.get(accountId);
        UpdateProfileRequest base = new UpdateProfileRequest(cur.firstName(), cur.lastName(), cur.phone(), cur.homeCityId(), cur.homeDistrictId(),
                cur.homeNeighborhoodId(), cur.language());
        // The email is not a field of the profile request, so sending it is 400 UNKNOWN_FIELD: it changes only through the person's own flow.
        AdminPatcher.Result<UpdateProfileRequest> merged = patcher.merge(base, request.changes(), UpdateProfileRequest.class, NOT_IN_CHANGES);
        accounts.updateProfile(accountId, merged.request());
        String note = AdminAudit.note(request.note());
        audit.record(ActivityActions.ADMIN_EDITED, ActivityActions.TARGET_ACCOUNT, accountId, null, accountId,
                AdminAudit.details(note, "fields", merged.changedFields()));
        return views.account(accountId);
    }

    // ---------------------------------------------------------------- provider and location

    @Override
    @Transactional
    public ProviderResponse editProvider(UUID providerId, AdminEditRequest request) {
        views.loadProvider(providerId);
        ProviderResponse cur = providers.get(providerId);
        ProviderRequest base = new ProviderRequest(request.version(), cur.providerType(), cur.name(), cur.description(), cur.phone(), cur.email(),
                cur.website(), cur.socialLinks(), cur.workingHoursText(), cur.ageMin(), cur.ageMax(), cur.activitiesText(), cur.activeAthleteCount(),
                cur.worksWithDisabilities(), cur.disabilityApproach(), toSet(cur.disabilityTypes()), cur.disabilityOtherText(),
                cur.staffExperienceText(), cur.disabilityNotes(),
                cur.keyPeople() == null ? null : cur.keyPeople().stream().map(k -> new KeyPersonRequest(k.name(), k.title(), k.phone(), k.email())).toList(),
                cur.monthlySummaryEmail(), WorkingHoursRules.toRequest(cur.workingHours()));
        AdminPatcher.Result<ProviderRequest> merged = patcher.merge(base, request.changes(), ProviderRequest.class, NOT_IN_CHANGES);
        ProviderResponse saved = providers.updateReplacingWorkingHours(providerId, merged.request());
        // Scoped to the provider: its team sees "Kursbul edited" with the note, so the note is written for them.
        audit.record(ActivityActions.ADMIN_EDITED, ActivityActions.TARGET_PROVIDER, providerId, providerId, null,
                AdminAudit.details(AdminAudit.note(request.note()), "fields", merged.changedFields()));
        return saved;
    }

    @Override
    @Transactional
    public LocationResponse editLocation(UUID providerId, UUID locationId, AdminEditRequest request) {
        views.loadProvider(providerId);
        LocationResponse cur = locations.get(providerId, locationId);
        LocationRequest base = new LocationRequest(request.version(), cur.label(), cur.addressLine(), cur.districtId(), cur.neighborhoodId(),
                cur.latitude(), cur.longitude(), cur.showExactAddress(), cur.primary(), cur.accessibility(), cur.otherAccessibilityText());
        AdminPatcher.Result<LocationRequest> merged = patcher.merge(base, request.changes(), LocationRequest.class, NOT_IN_CHANGES);
        LocationResponse saved = locations.update(providerId, locationId, merged.request());
        audit.record(ActivityActions.ADMIN_EDITED, ActivityActions.TARGET_LOCATION, locationId, providerId, null,
                AdminAudit.details(AdminAudit.note(request.note()), "fields", merged.changedFields()));
        return saved;
    }

    @Override
    @Transactional
    public List<TransitStopResponse> replaceTransitStops(UUID providerId, UUID locationId, AdminTransitStopsRequest request) {
        views.loadProvider(providerId);
        List<TransitStopResponse> saved = locations.replaceStops(providerId, locationId, request.stops());
        // Scoped to the provider like the other location edits; the note is written for the team, no stop names or values in the entry.
        audit.record(ActivityActions.ADMIN_EDITED, ActivityActions.TARGET_LOCATION, locationId, providerId, null,
                AdminAudit.details(AdminAudit.note(request.note()), "fields", List.of("transitStops"), "stopCount", saved.size()));
        return saved;
    }

    // ---------------------------------------------------------------- course

    @Override
    @Transactional
    public CourseResponse editCourse(UUID courseId, AdminEditRequest request) {
        CourseEntity row = courseRows.findById(courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        UUID providerId = row.getProvider().getId();
        CourseResponse c = courses.get(providerId, courseId);
        CourseRequest base = new CourseRequest(request.version(), c.type(), c.lessonFormat(), c.name(), c.description(),
                c.branch() == null ? null : c.branch().id(), c.customBranchName(),
                c.subBranches() == null ? null : toSet(c.subBranches().stream().map(NamedRefResponse::id).toList()),
                c.para(), c.locationMode(), c.locationId(), c.gender(), toInt(c.ageMin()), toInt(c.ageMax()), toInt(c.gradeMin()),
                toInt(c.gradeMax()), c.allGradeLevels(), c.level(), c.tryoutRequired(), c.freeTrial(), c.disabilityApproach(),
                toSet(c.disabilityTypes()), c.disabilityOtherText(), c.adaptationsText(), c.companionAllowed(), c.healthWarnings(),
                c.healthReportRequired(), c.periodType(), c.startDate(), c.endDate(),
                map(c.scheduleSlots(), s -> new ScheduleSlotRequest(s.dayOfWeek(), s.startTime(), s.endTime())),
                c.free(), c.priceAmount(), c.currency(), c.billingPeriod(), c.priceNotes(), c.discountType(), c.discountValue(), c.discountEndsAt(), c.equipmentNeeded(), c.equipmentProvided(),
                c.equipmentBuy(), c.equipmentRent(), c.equipmentDescription(), c.equipmentCostNote(), c.hasOtherFees(), c.otherFees(),
                c.capacity(), toInt(c.instructorCount()), c.instructorNames());
        AdminPatcher.Result<CourseRequest> merged = patcher.merge(base, request.changes(), CourseRequest.class, NOT_IN_CHANGES);
        CourseResponse saved = courses.update(providerId, courseId, merged.request());
        audit.record(ActivityActions.ADMIN_EDITED, ActivityActions.TARGET_COURSE, courseId, providerId, null,
                AdminAudit.details(AdminAudit.note(request.note()), "fields", merged.changedFields()));
        return saved;
    }

    // ---------------------------------------------------------------- plan

    /**
     * Admin panel A3: only to fix a problem, for example a store purchase that arrived with the wrong product. Changes the plan of the
     * running (ACTIVE or GRACE) membership row; dates, source and payer stay. There is no membership without a store purchase (Q57: no
     * admin grant), so a provider in its free period or without a membership is 409 NO_RUNNING_MEMBERSHIP. The next store notification
     * for the purchase sets the plan from the store's product again: the store stays the source of truth.
     */
    @Override
    @Transactional
    public AdminProviderResponse switchPlan(UUID providerId, AdminPlanRequest request) {
        ProviderEntity p = views.loadProvider(providerId);
        if (!SWITCHABLE_PLANS.contains(request.plan())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "The plan must be STARTER or PRO.");
        }
        List<ProviderMembershipEntity> current = memberships.findCurrent(providerId, clock.instant(), PageRequest.of(0, 1));
        if (current.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT, "NO_RUNNING_MEMBERSHIP",
                    "The provider has no running membership. A membership starts only with a store purchase.");
        }
        ProviderMembershipEntity m = current.get(0);
        String from = m.getPlan().getCode();
        if (from.equals(request.plan())) {
            throw new ApiException(HttpStatus.CONFLICT, "PLAN_ALREADY_SET", "The membership already has this plan.");
        }
        PlanEntity plan = plans.findByCode(request.plan())
                .orElseThrow(() -> new IllegalStateException("Plan " + request.plan() + " is missing (V25 seeds it)."));
        m.setPlan(plan);
        memberships.saveAndFlush(m);
        audit.record(ActivityActions.ADMIN_PLAN_CHANGED, ActivityActions.TARGET_MEMBERSHIP, m.getId(), providerId, null,
                AdminAudit.details(AdminAudit.note(request.note()), "from", from, "to", request.plan()));
        return views.provider(p);
    }

    private static Integer toInt(Short s) {
        return s == null ? null : s.intValue();
    }

    private static <T> Set<T> toSet(List<T> list) {
        return list == null ? null : new LinkedHashSet<>(list);
    }

    private static <A, B> List<B> map(List<A> list, Function<A, B> f) {
        return list == null ? null : list.stream().map(f).toList();
    }
}
