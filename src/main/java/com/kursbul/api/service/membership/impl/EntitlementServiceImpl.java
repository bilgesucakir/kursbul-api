package com.kursbul.api.service.membership.impl;

import com.kursbul.api.config.MembershipProperties;
import com.kursbul.api.dto.membership.EntitlementResponse;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.plan.PlanEntitlementEntity;
import com.kursbul.api.entity.plan.enums.FeatureKey;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.plan.PlanEntitlementRepository;
import com.kursbul.api.repository.plan.PlanRepository;
import com.kursbul.api.repository.provider.ProviderInvitationRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.membership.MembershipSnapshot;
import com.kursbul.api.service.membership.support.MembershipResolver;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plan gating from data (doc 12 section 12, docs/27-api-membership.md). The effective plan is the running membership's
 * plan (also during its free trial, which has the entitlements of its plan), STARTER when nothing runs (the provider can still prepare drafts), and PRO
 * for everybody while {@code kursbul.membership.enforce} is off. The numbers live in {@code plan_entitlement} and change by data only.
 */
@Service
public class EntitlementServiceImpl implements EntitlementService {

    static final String PRO = "PRO";
    static final String STARTER = "STARTER";

    private final MembershipResolver resolver;
    private final PlanRepository plans;
    private final PlanEntitlementRepository entitlementRows;
    private final CourseRepository courses;
    private final ProviderMemberRepository members;
    private final ProviderInvitationRepository invitations;
    private final LocationRepository locations;
    private final MembershipProperties props;
    private final Clock clock;

    public EntitlementServiceImpl(MembershipResolver resolver, PlanRepository plans, PlanEntitlementRepository entitlementRows,
                                  CourseRepository courses, ProviderMemberRepository members, ProviderInvitationRepository invitations,
                                  LocationRepository locations, MembershipProperties props, Clock clock) {
        this.resolver = resolver;
        this.plans = plans;
        this.entitlementRows = entitlementRows;
        this.courses = courses;
        this.members = members;
        this.invitations = invitations;
        this.locations = locations;
        this.props = props;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public boolean check(UUID providerId, FeatureKey key) {
        PlanEntitlementEntity e = entitlementsOf(providerId).get(key);
        return e != null && e.getEnabled();
    }

    @Override
    @Transactional(readOnly = true)
    public Integer limit(UUID providerId, FeatureKey key) {
        PlanEntitlementEntity e = entitlementsOf(providerId).get(key);
        // A key the plan does not have is closed (0), not unlimited.
        return e == null ? Integer.valueOf(0) : e.getLimitValue();
    }

    @Override
    @Transactional(readOnly = true)
    public void require(UUID providerId, FeatureKey key) {
        if (props.enforce() && !check(providerId, key)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "PLAN_FEATURE_NOT_INCLUDED",
                    "This feature is not included in your plan (" + key.name() + ").");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void requireBelowLimit(UUID providerId, FeatureKey key, long current) {
        String planCode;
        if (props.enforce()) {
            planCode = effectivePlanCode(providerId);
        } else {
            // Başlangıç keeps its limits even before launch (owner 2026-12-23): a kurum that chose it meets them from day one.
            // Everyone else (Pro, no membership yet) stays open until enforce is switched on.
            MembershipSnapshot s = resolver.snapshot(providerId);
            if (s.state() == MembershipState.NONE || !STARTER.equals(s.planCode())) {
                return;
            }
            planCode = STARTER;
        }
        PlanEntitlementEntity e = entitlementsOfPlan(planCode).get(key);
        boolean closed = e == null || !e.getEnabled();
        Integer limit = e == null ? Integer.valueOf(0) : e.getLimitValue();
        if (closed || (limit != null && current >= limit)) {
            int allowed = closed ? 0 : limit;
            // 403: the request is well formed (not 400) but the plan does not allow one more. details name the limit, so the
            // apps can say "Başlangıç: 10 kurs"; other plans only hear that the limit for this is reached.
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("feature", key.name());
            details.put("limit", allowed);
            details.put("planCode", planCode);
            String message = STARTER.equals(planCode)
                    ? "You have reached the limit of your Starter plan (" + allowed + "). To add more, consider moving to Pro in the app."
                    : "You have reached the limit for this.";
            throw ApiException.withDetails(HttpStatus.FORBIDDEN, "PLAN_LIMIT_REACHED", message, details);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<EntitlementResponse> list(UUID providerId) {
        // The kurum's own plan, also while enforce is off: the list says what the plan allows (Üyelik, "Plan limitleri"),
        // the gates above stay open before launch.
        Map<FeatureKey, PlanEntitlementEntity> all = entitlementsOfPlan(ownPlanCode(providerId));
        List<EntitlementResponse> out = new ArrayList<>();
        for (FeatureKey key : FeatureKey.values()) {
            PlanEntitlementEntity e = all.get(key);
            boolean enabled = e != null && e.getEnabled();
            out.add(new EntitlementResponse(key, enabled, key.isLimit() && e != null ? e.getLimitValue() : null,
                    key.isLimit() ? used(providerId, key) : null));
        }
        return out;
    }

    // ---------------------------------------------------------------- internals

    private Map<FeatureKey, PlanEntitlementEntity> entitlementsOf(UUID providerId) {
        return entitlementsOfPlan(effectivePlanCode(providerId));
    }

    private Map<FeatureKey, PlanEntitlementEntity> entitlementsOfPlan(String planCode) {
        Map<FeatureKey, PlanEntitlementEntity> map = new EnumMap<>(FeatureKey.class);
        plans.findByCode(planCode).ifPresent(plan ->
                entitlementRows.findByPlanId(plan.getId()).forEach(e -> map.put(e.getId().getFeatureKey(), e)));
        return map;
    }

    private String effectivePlanCode(UUID providerId) {
        if (!props.enforce()) {
            return PRO;
        }
        return ownPlanCode(providerId);
    }

    /** The plan the kurum is on (STARTER when nothing runs), whether or not the rules are enforced. */
    private String ownPlanCode(UUID providerId) {
        MembershipSnapshot s = resolver.snapshot(providerId);
        return s.state() == MembershipState.NONE ? STARTER : s.planCode();
    }

    private long used(UUID providerId, FeatureKey key) {
        return switch (key) {
            case MAX_COURSES -> courses.countByProvider_IdAndStatus(providerId, CourseStatus.PUBLISHED);
            case MAX_MANAGERS -> members.countMembers(providerId) + invitations.countOpen(providerId, clock.instant());
            case MAX_LOCATIONS -> locations.countByProvider_Id(providerId);
            default -> 0L;
        };
    }
}
