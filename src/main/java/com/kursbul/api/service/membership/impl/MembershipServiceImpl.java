package com.kursbul.api.service.membership.impl;

import com.kursbul.api.config.MembershipProperties;
import com.kursbul.api.dto.membership.MembershipResponse;
import com.kursbul.api.entity.activitylog.enums.ActorRole;
import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.membership.enums.MembershipStatus;
import com.kursbul.api.entity.provider.enums.ProviderMemberRole;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.membership.ProviderMembershipRepository;
import com.kursbul.api.repository.provider.ProviderMemberRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.activitylog.ActivityLogService;
import com.kursbul.api.service.membership.EntitlementService;
import com.kursbul.api.service.membership.MembershipService;
import com.kursbul.api.service.membership.MembershipSnapshot;
import com.kursbul.api.service.membership.support.MembershipResolver;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The membership state of a provider and the publishing gate (docs/27-api-membership.md). */
@Service
public class MembershipServiceImpl implements MembershipService {

    private final MembershipResolver resolver;
    private final EntitlementService entitlements;
    private final ProviderMembershipRepository memberships;
    private final ProviderMemberRepository members;
    private final ActivityLogService activity;
    private final MembershipProperties props;

    public MembershipServiceImpl(MembershipResolver resolver, EntitlementService entitlements, ProviderMembershipRepository memberships,
                                 ProviderMemberRepository members, ActivityLogService activity, MembershipProperties props) {
        this.resolver = resolver;
        this.entitlements = entitlements;
        this.memberships = memberships;
        this.members = members;
        this.activity = activity;
        this.props = props;
    }

    @Override
    @Transactional(readOnly = true)
    public MembershipSnapshot snapshot(UUID providerId) {
        return resolver.snapshot(providerId);
    }

    @Override
    @Transactional(readOnly = true)
    public MembershipResponse get(UUID providerId) {
        MembershipSnapshot s = resolver.snapshot(providerId);
        boolean mine = s.payerId() != null && s.payerId().equals(Caller.accountId());
        return new MembershipResponse(s.state(), s.planCode(), s.freePeriodEndsAt(), s.expiresAt(),
                s.source() != null ? s.source().name() : s.state() == MembershipState.FREE_PERIOD ? "FREE_PERIOD" : null, s.autoRenew(), mine,
                entitlements.list(providerId), props.enforce(), "app");
    }

    @Override
    @Transactional(readOnly = true)
    public void requirePublishing(UUID providerId) {
        if (!props.enforce()) {
            return;
        }
        if (!resolver.snapshot(providerId).hasAccess()) {
            // 403, not 402: 402 is not used anywhere else in this API.
            throw new ApiException(HttpStatus.FORBIDDEN, "MEMBERSHIP_REQUIRED",
                    "To publish a course you need a membership or the free period. Get your membership in the app.");
        }
    }

    @Override
    @Transactional
    public void revokeIfPayerLostOwnership(UUID accountId, UUID providerId) {
        for (ProviderMembershipEntity m : memberships.findLivePaidBy(accountId)) {
            if (m.getProvider().getId().equals(providerId) && !members.hasRole(providerId, accountId, ProviderMemberRole.OWNER)) {
                end(m);
            }
        }
    }

    @Override
    @Transactional
    public void revokeAllPaidBy(UUID accountId) {
        memberships.findLivePaidBy(accountId).forEach(this::end);
    }

    private void end(ProviderMembershipEntity m) {
        m.setStatus(MembershipStatus.REVOKED);
        memberships.saveAndFlush(m);
        activity.record(null, ActorRole.SYSTEM, m.getProvider().getId(), null, ActivityActions.MEMBERSHIP_REVOKED,
                ActivityActions.TARGET_MEMBERSHIP, m.getId(), Map.of("reason", "PAYER_LEFT", "plan", m.getPlan().getCode()));
    }
}
