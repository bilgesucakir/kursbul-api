package com.kursbul.api.repository.account;

import com.kursbul.api.entity.account.DeviceTokenEntity;
import com.kursbul.api.entity.account.enums.DevicePlatform;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link DeviceTokenEntity} (push targets, doc 35). */
public interface DeviceTokenRepository extends JpaRepository<DeviceTokenEntity, UUID> {

    Optional<DeviceTokenEntity> findByToken(String token);

    Optional<DeviceTokenEntity> findByIdAndAccount_Id(UUID id, UUID accountId);

    /** The phones of an account, least recently seen first (the oldest goes when the cap is reached). */
    @Query("select d from DeviceTokenEntity d where d.account.id = :accountId order by d.lastSeenAt asc nulls first, d.createdAt asc")
    List<DeviceTokenEntity> findOfAccountOldestFirst(@Param("accountId") UUID accountId);

    List<DeviceTokenEntity> findByAccount_IdAndPlatformIn(UUID accountId, Collection<DevicePlatform> platforms);

    /** Tokens FCM said are no longer valid (the app was removed or the token was replaced). */
    @Modifying(flushAutomatically = true)
    @Query("delete from DeviceTokenEntity d where d.token in :tokens")
    int deleteByTokenIn(@Param("tokens") Collection<String> tokens);
}
