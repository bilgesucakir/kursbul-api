package com.kursbul.api.repository.location;

import com.kursbul.api.entity.location.LocationEntity;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link LocationEntity}. */
public interface LocationRepository extends JpaRepository<LocationEntity, UUID> {

    @Query("select l from LocationEntity l join fetch l.district d join fetch d.city left join fetch l.neighborhood where l.provider.id = :providerId order by l.createdAt")
    List<LocationEntity> findAllOfProvider(@Param("providerId") UUID providerId);

    @Query("select l from LocationEntity l join fetch l.district d join fetch d.city left join fetch l.neighborhood where l.id = :id and l.provider.id = :providerId")
    Optional<LocationEntity> findOfProvider(@Param("id") UUID id, @Param("providerId") UUID providerId);

    /** The location with a row lock: serialises photo uploads and re-ordering, so the limit of 8 cannot be passed by two requests at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from LocationEntity l where l.id = :id and l.provider.id = :providerId")
    Optional<LocationEntity> findOfProviderForUpdate(@Param("id") UUID id, @Param("providerId") UUID providerId);

    long countByProvider_Id(UUID providerId);

    @Query("select count(l) > 0 from LocationEntity l where l.provider.id = :providerId and l.primary = true")
    boolean existsPrimary(@Param("providerId") UUID providerId);

    /**
     * Clears the primary flag of the provider's other locations. Runs BEFORE the new primary is set, because of the
     * partial unique index (one primary per provider). Does not clear the persistence context.
     */
    @Modifying(flushAutomatically = true)
    @Query("update versioned LocationEntity l set l.primary = false where l.provider.id = :providerId and l.primary = true and l.id <> :exceptId")
    int clearPrimaryExcept(@Param("providerId") UUID providerId, @Param("exceptId") UUID exceptId);

    @Modifying(flushAutomatically = true)
    @Query("update versioned LocationEntity l set l.primary = false where l.provider.id = :providerId and l.primary = true")
    int clearPrimary(@Param("providerId") UUID providerId);
}
