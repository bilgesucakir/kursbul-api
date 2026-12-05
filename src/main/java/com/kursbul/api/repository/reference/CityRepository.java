package com.kursbul.api.repository.reference;

import com.kursbul.api.entity.reference.CityEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link CityEntity}. */
public interface CityRepository extends JpaRepository<CityEntity, Integer> {

    List<CityEntity> findAllByOrderByPlateCodeAsc();

    Optional<CityEntity> findBySlug(String slug);
}
