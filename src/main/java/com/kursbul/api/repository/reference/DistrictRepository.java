package com.kursbul.api.repository.reference;

import com.kursbul.api.entity.reference.DistrictEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link DistrictEntity}. */
public interface DistrictRepository extends JpaRepository<DistrictEntity, Integer> {

    List<DistrictEntity> findByCity_Id(Integer cityId);

    Optional<DistrictEntity> findByCity_IdAndSlug(Integer cityId, String slug);
}
