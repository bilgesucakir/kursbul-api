package com.kursbul.api.service.membership.support;

import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.membership.enums.MembershipStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.membership.ProviderMembershipRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.service.membership.MembershipSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Works out the membership state of a provider: a running store membership (ACTIVE, or GRACE when the renewal payment failed) on
 * STARTER or PRO, possibly in its free trial; otherwise NONE. There is no free month of its own any more: the free month is the
 * store's free trial of the plan bought (owner 2026-12-23, doc 27). Shared by {@code MembershipService} and
 * {@code EntitlementService}. The public search asks the same question in SQL ({@code PublicVisibilitySql}); both use the same rules.
 */
@Component
public class MembershipResolver {

    private final ProviderRepository providers;
    private final ProviderMembershipRepository memberships;
    private final Clock clock;

    public MembershipResolver(ProviderRepository providers, ProviderMembershipRepository memberships, Clock clock) {
        this.providers = providers;
        this.memberships = memberships;
        this.clock = clock;
    }

    public MembershipSnapshot snapshot(UUID providerId) {
        if (!providers.existsById(providerId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found.");
        }
        Instant now = clock.instant();
        List<ProviderMembershipEntity> current = memberships.findCurrent(providerId, now, PageRequest.of(0, 1));
        if (!current.isEmpty()) {
            ProviderMembershipEntity m = current.get(0);
            boolean grace = m.getStatus() == MembershipStatus.GRACE;
            return new MembershipSnapshot(grace ? MembershipState.GRACE : MembershipState.ACTIVE, m.getPlan().getCode(), m.isFreeTrial(),
                    grace ? m.getGraceExpiresAt() : m.getExpiresAt(), m.getSource(), m.isAutoRenew(),
                    m.getPurchasedBy() == null ? null : m.getPurchasedBy().getId());
        }
        // Nothing running: show the newest bought membership (its end date and source), if there is one.
        List<ProviderMembershipEntity> newest = memberships.findNewest(providerId, PageRequest.of(0, 1));
        if (!newest.isEmpty()) {
            ProviderMembershipEntity m = newest.get(0);
            return new MembershipSnapshot(MembershipState.NONE, null, false, m.getExpiresAt(), m.getSource(), m.isAutoRenew(), null);
        }
        return new MembershipSnapshot(MembershipState.NONE, null, false, null, null, null, null);
    }
}
