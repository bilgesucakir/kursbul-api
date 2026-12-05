package com.kursbul.api.repository.reference;

import com.kursbul.api.entity.reference.NeighborhoodEntity;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link NeighborhoodEntity}. */
public interface NeighborhoodRepository extends JpaRepository<NeighborhoodEntity, Integer> {

    List<NeighborhoodEntity> findByDistrict_Id(Integer districtId);

    /** The neighbourhood with its district and province loaded in one query (no lazy loading later). */
    @Query("select n from NeighborhoodEntity n join fetch n.district d join fetch d.city where n.id = :id")
    Optional<NeighborhoodEntity> findWithPlace(@Param("id") Integer id);
}
