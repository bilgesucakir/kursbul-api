package com.kursbul.api.repository.equipment;

import com.kursbul.api.entity.equipment.EquipmentItemEntity;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link EquipmentItemEntity}. An item is always looked up together with the provider of the path (another provider's is a 404). */
public interface EquipmentItemRepository extends JpaRepository<EquipmentItemEntity, UUID> {

    Optional<EquipmentItemEntity> findByIdAndProvider_Id(UUID id, UUID providerId);

    /** The item with a row lock: every change of the stock (increase, adjustment, give-out, return) goes through this, so two requests cannot both pass a stock check. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from EquipmentItemEntity i where i.id = :id and i.provider.id = :providerId")
    Optional<EquipmentItemEntity> lockByIdAndProvider(@Param("id") UUID id, @Param("providerId") UUID providerId);

    Optional<EquipmentItemEntity> findByProvider_IdAndNameKey(UUID providerId, String nameKey);

    List<EquipmentItemEntity> findByProvider_IdAndNameKeyIn(UUID providerId, Collection<String> nameKeys);

    /** The items of a provider locked in a fixed order (the import locks all items it touches; the order avoids deadlocks). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select i from EquipmentItemEntity i where i.provider.id = :providerId and i.nameKey in :keys order by i.id")
    List<EquipmentItemEntity> lockByProviderAndKeys(@Param("providerId") UUID providerId, @Param("keys") Collection<String> keys);

    /** Items with the quantity out on returnable loans: rows of (item, out). */
    @Query(value = "select i, (select coalesce(sum(l.quantity - l.returnedQuantity), 0) from EquipmentLoanEntity l "
            + "where l.item = i and l.returnable = true and l.returnedQuantity < l.quantity) from EquipmentItemEntity i where i.provider.id = :providerId",
            countQuery = "select count(i) from EquipmentItemEntity i where i.provider.id = :providerId")
    Page<Object[]> findWithOut(@Param("providerId") UUID providerId, Pageable pageable);

    /** Same, for a name search on the match key. */
    @Query(value = "select i, (select coalesce(sum(l.quantity - l.returnedQuantity), 0) from EquipmentLoanEntity l "
            + "where l.item = i and l.returnable = true and l.returnedQuantity < l.quantity) from EquipmentItemEntity i "
            + "where i.provider.id = :providerId and i.nameKey like :pattern escape '!'",
            countQuery = "select count(i) from EquipmentItemEntity i where i.provider.id = :providerId and i.nameKey like :pattern escape '!'")
    Page<Object[]> searchWithOut(@Param("providerId") UUID providerId, @Param("pattern") String pattern, Pageable pageable);

    /** All items of a provider with their out quantity, by name key (the stock sheet of the export). */
    @Query("select i, (select coalesce(sum(l.quantity - l.returnedQuantity), 0) from EquipmentLoanEntity l "
            + "where l.item = i and l.returnable = true and l.returnedQuantity < l.quantity) from EquipmentItemEntity i "
            + "where i.provider.id = :providerId order by i.nameKey, i.id")
    List<Object[]> allWithOut(@Param("providerId") UUID providerId);

    long countByProvider_Id(UUID providerId);
}
