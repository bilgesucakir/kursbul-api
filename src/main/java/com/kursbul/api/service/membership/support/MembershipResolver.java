package com.kursbul.api.service.membership.support;

import com.kursbul.api.config.MembershipProperties;
import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.membership.enums.MembershipStatus;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.membership.ProviderMembershipRepository;
import com.kursbul.api.repository.provider.ProviderRepository;
import com.kursbul.api.service.membership.MembershipSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Works out the membership state of a provider: a running paid membership (ACTIVE, or GRACE when the renewal payment
 * failed) wins over the free period, which is {@code provider.created_at + kursbul.membership.free-period}. Shared by
 * {@code MembershipService} and {@code EntitlementService}. The public search asks the same question in SQL
 * ({@code PublicVisibilitySql}); both use the same rules.
 */
@Component
public class MembershipResolver {

    public static final String FREE_PERIOD_PLAN = "FREE_PERIOD";

    private final ProviderRepository providers;
    private final ProviderMembershipRepository memberships;
    private final MembershipProperties props;
    private final Clock clock;

    public MembershipResolver(ProviderRepository providers, ProviderMembershipRepository memberships, MembershipProperties props, Clock clock) {
        this.providers = providers;
        this.memberships = memberships;
        this.props = props;
        this.clock = clock;
    }

    public MembershipSnapshot snapshot(UUID providerId) {
        ProviderEntity provider = providers.findById(providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROVIDER_NOT_FOUND", "Provider not found."));
        Instant now = clock.instant();
        Instant freeEnds = provider.getCreatedAt().atOffset(ZoneOffset.UTC).plus(props.freePeriod()).toInstant();
        List<ProviderMembershipEntity> current = memberships.findCurrent(providerId, now, PageRequest.of(0, 1));
        if (!current.isEmpty()) {
            ProviderMembershipEntity m = current.get(0);
            boolean grace = m.getStatus() == MembershipStatus.GRACE;
            return new MembershipSnapshot(grace ? MembershipState.GRACE : MembershipState.ACTIVE, m.getPlan().getCode(), freeEnds,
                    grace ? m.getGraceExpiresAt() : m.getExpiresAt(), m.getSource(), m.isAutoRenew(),
                    m.getPurchasedBy() == null ? null : m.getPurchasedBy().getId());
        }
        if (freeEnds.isAfter(now)) {
            return new MembershipSnapshot(MembershipState.FREE_PERIOD, FREE_PERIOD_PLAN, freeEnds, freeEnds, null, null, null);
        }
        // Nothing running: show the newest bought membership (its end date and source), if there is one.
        List<ProviderMembershipEntity> newest = memberships.findNewest(providerId, PageRequest.of(0, 1));
        if (!newest.isEmpty()) {
            ProviderMembershipEntity m = newest.get(0);
            return new MembershipSnapshot(MembershipState.NONE, null, freeEnds, m.getExpiresAt(), m.getSource(), m.isAutoRenew(), null);
        }
        return new MembershipSnapshot(MembershipState.NONE, null, freeEnds, null, null, null, null);
    }
}
