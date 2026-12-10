package com.kursbul.api.repository.chat;

import com.kursbul.api.entity.chat.ConversationEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link ConversationEntity}. Every lookup of one thread is scoped by its side (the account of
 * the path, or the provider of the path), so another side's thread is a 404. Everything the mappers show is loaded with the thread.
 */
public interface ConversationRepository extends JpaRepository<ConversationEntity, UUID>, JpaSpecificationExecutor<ConversationEntity> {

    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Optional<ConversationEntity> findByIdAndUserAccount_Id(UUID id, UUID accountId);

    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Optional<ConversationEntity> findByIdAndProvider_Id(UUID id, UUID providerId);

    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Optional<ConversationEntity> findByProvider_IdAndUserAccount_Id(UUID providerId, UUID accountId);

    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Page<ConversationEntity> findByUserAccount_Id(UUID accountId, Pageable pageable);

    /** The threads the user blocked (the provider's own block is not the user's business), newest block first. */
    @EntityGraph(attributePaths = {"provider"})
    @Query("select c from ConversationEntity c where c.userAccount.id = :accountId and c.userBlockedAt is not null order by c.userBlockedAt desc, c.id desc")
    List<ConversationEntity> findBlockedByUser(@Param("accountId") UUID accountId);

    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Page<ConversationEntity> findByProvider_Id(UUID providerId, Pageable pageable);

    /** The provider's list with a fixed sort given by the specification (doc 21); everything the mapper shows is loaded with the page. */
    @Override
    @EntityGraph(attributePaths = {"provider", "userAccount", "course"})
    Page<ConversationEntity> findAll(Specification<ConversationEntity> spec, Pageable pageable);


    /** Rows [providerId, userAccountId, conversationId] for the pairs of a page of applications (one query per page; the caller keeps the exact pairs). */
    @Query("select c.provider.id, c.userAccount.id, c.id from ConversationEntity c where c.provider.id in :providerIds and c.userAccount.id in :accountIds")
    List<Object[]> idsOf(@Param("providerIds") java.util.Collection<UUID> providerIds, @Param("accountIds") java.util.Collection<UUID> accountIds);

    /**
     * Moves the one read mark of the provider side forward (never back) for the whole provider. One statement, so two managers
     * at once cannot undo each other. Nobody is stored as "who read".
     */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "update conversation set provider_read_at = greatest(coalesce(provider_read_at, :at), :at) where id = :id")
    int markReadByProvider(@Param("id") UUID conversationId, @Param("at") Instant at);
}
