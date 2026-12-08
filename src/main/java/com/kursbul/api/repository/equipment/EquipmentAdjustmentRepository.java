package com.kursbul.api.repository.equipment;

import com.kursbul.api.entity.equipment.EquipmentAdjustmentEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link EquipmentAdjustmentEntity}. */
public interface EquipmentAdjustmentRepository extends JpaRepository<EquipmentAdjustmentEntity, UUID> {

    @EntityGraph(attributePaths = {"recordedBy"})
    List<EquipmentAdjustmentEntity> findByItem_IdOrderByCreatedAtDescIdDesc(UUID itemId, Pageable pageable);

    long countByItem_Id(UUID itemId);
}
