package com.kursbul.api.repository.promotion;

import com.kursbul.api.entity.promotion.PromotionEntity;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link PromotionEntity}. */
public interface PromotionRepository extends JpaRepository<PromotionEntity, UUID> {

    /** What the users see: the given status (ACTIVE) and {@code now} inside [startsAt, endsAt), in the page order. */
    @Query("""
            select p from PromotionEntity p
            where p.status = :status and p.startsAt <= :now and p.endsAt > :now
            order by p.sortOrder asc, p.startsAt asc, p.id asc
            """)
    List<PromotionEntity> findShown(@Param("status") PromotionStatus status, @Param("now") Instant now);

    Page<PromotionEntity> findByStatus(PromotionStatus status, Pageable pageable);
}
