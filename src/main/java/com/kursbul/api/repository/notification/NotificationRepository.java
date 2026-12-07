package com.kursbul.api.repository.notification;

import com.kursbul.api.entity.notification.NotificationEntity;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link NotificationEntity}. Every lookup is scoped by the account of the path. */
public interface NotificationRepository extends JpaRepository<NotificationEntity, UUID> {

    /** Every notification of the account, newest first (only for "download my data"; the list endpoints are paged). */
    @Query("select n from NotificationEntity n where n.account.id = :accountId order by n.createdAt desc, n.id desc")
    List<NotificationEntity> findByAccountOrdered(@Param("accountId") UUID accountId);

    Page<NotificationEntity> findByAccount_Id(UUID accountId, Pageable pageable);

    Page<NotificationEntity> findByAccount_IdAndReadAtIsNull(UUID accountId, Pageable pageable);

    long countByAccount_IdAndReadAtIsNull(UUID accountId);

    Optional<NotificationEntity> findByIdAndAccount_Id(UUID id, UUID accountId);

    /** Does the account already have an unread NEW_MESSAGE notice for this conversation? (chat notices are coalesced, doc 21) */
    @Query(nativeQuery = true, value = "select count(*) > 0 from notification where account_id = :accountId and type = 'NEW_MESSAGE' "
            + "and read_at is null and payload ->> 'conversationId' = :conversationId")
    boolean hasUnreadMessageNotice(@Param("accountId") UUID accountId, @Param("conversationId") String conversationId);

    /** Marks the account's NEW_MESSAGE notices of one conversation as read (it read the thread). The persistence context is not cleared on purpose. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "update notification set read_at = :now where account_id = :accountId and type = 'NEW_MESSAGE' "
            + "and read_at is null and payload ->> 'conversationId' = :conversationId")
    int markMessageNoticesRead(@Param("accountId") UUID accountId, @Param("conversationId") String conversationId, @Param("now") Instant now);

    /** The provider side shares one read state (doc 21): marks the NEW_MESSAGE notices of one conversation as read for every manager of the provider. */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "update notification set read_at = :now where type = 'NEW_MESSAGE' and read_at is null "
            + "and payload ->> 'conversationId' = :conversationId "
            + "and account_id in (select pm.account_id from provider_member pm where pm.provider_id = :providerId)")
    int markMessageNoticesReadForProvider(@Param("providerId") UUID providerId, @Param("conversationId") String conversationId, @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update NotificationEntity n set n.readAt = :now where n.account.id = :accountId and n.readAt is null")
    int markAllRead(@Param("accountId") UUID accountId, @Param("now") Instant now);
}
