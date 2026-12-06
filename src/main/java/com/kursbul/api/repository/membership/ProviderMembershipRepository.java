package com.kursbul.api.repository.membership;

import com.kursbul.api.entity.membership.ProviderMembershipEntity;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link ProviderMembershipEntity}. */
public interface ProviderMembershipRepository extends JpaRepository<ProviderMembershipEntity, UUID> {

    /** The memberships of a provider that give access at {@code now}, best first (latest end first). Use a page of one. */
    @Query("""
            select m from ProviderMembershipEntity m join fetch m.plan
            where m.provider.id = :providerId
              and ((m.status = com.kursbul.api.entity.membership.enums.MembershipStatus.ACTIVE and m.expiresAt > :now)
                or (m.status = com.kursbul.api.entity.membership.enums.MembershipStatus.GRACE and m.graceExpiresAt > :now))
            order by m.expiresAt desc
            """)
    List<ProviderMembershipEntity> findCurrent(@Param("providerId") UUID providerId, @Param("now") Instant now, Pageable page);

    /** The newest membership of the provider, whatever its status (shown when nothing is current). */
    @Query("select m from ProviderMembershipEntity m join fetch m.plan where m.provider.id = :providerId order by m.expiresAt desc")
    List<ProviderMembershipEntity> findNewest(@Param("providerId") UUID providerId, Pageable page);

    @Query("select m from ProviderMembershipEntity m join fetch m.plan where m.source = :source and m.storeOriginalTransactionId = :transactionId")
    Optional<ProviderMembershipEntity> findByTransaction(@Param("source") MembershipSource source, @Param("transactionId") String transactionId);

    /** The memberships this account paid for and that still count (ACTIVE or GRACE): used by the payer rule (Q58). */
    @Query("""
            select m from ProviderMembershipEntity m
            where m.purchasedBy.id = :accountId
              and m.status in (com.kursbul.api.entity.membership.enums.MembershipStatus.ACTIVE,
                               com.kursbul.api.entity.membership.enums.MembershipStatus.GRACE)
            """)
    List<ProviderMembershipEntity> findLivePaidBy(@Param("accountId") UUID accountId);

    @Query("""
            select m from ProviderMembershipEntity m
            where m.provider.id = :providerId and m.purchasedBy is not null
              and m.status in (com.kursbul.api.entity.membership.enums.MembershipStatus.ACTIVE,
                               com.kursbul.api.entity.membership.enums.MembershipStatus.GRACE)
            """)
    List<ProviderMembershipEntity> findLiveWithPayer(@Param("providerId") UUID providerId);
}
