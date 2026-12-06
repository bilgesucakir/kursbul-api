package com.kursbul.api.repository.membership;

import com.kursbul.api.entity.membership.StoreNotificationEntity;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link StoreNotificationEntity}. */
public interface StoreNotificationRepository extends JpaRepository<StoreNotificationEntity, UUID> {

    /**
     * Claims a notification id: inserts the row, or does nothing when it exists. Returns 1 for the first delivery, 0 for a duplicate.
     * The id column has no database default, so it is given.
     */
    @Modifying
    @Query(value = """
            insert into store_notification (id, source, notification_uuid, notification_type, subtype, received_at, result)
            values (:id, :source, :notificationUuid, :type, :subtype, now(), 'PROCESSING')
            on conflict (source, notification_uuid) do nothing
            """, nativeQuery = true)
    int claim(@Param("id") UUID id, @Param("source") String source, @Param("notificationUuid") String notificationUuid,
              @Param("type") String type, @Param("subtype") String subtype);

    @Modifying
    @Query(value = "update store_notification set result = :result where source = :source and notification_uuid = :notificationUuid", nativeQuery = true)
    int setResult(@Param("source") String source, @Param("notificationUuid") String notificationUuid, @Param("result") String result);
}
