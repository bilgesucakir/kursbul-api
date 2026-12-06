package com.kursbul.api.repository.plan;

import com.kursbul.api.entity.plan.PlanEntitlementEntity;
import com.kursbul.api.entity.plan.PlanEntitlementId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link PlanEntitlementEntity}. */
public interface PlanEntitlementRepository extends JpaRepository<PlanEntitlementEntity, PlanEntitlementId> {

    @Query("select e from PlanEntitlementEntity e where e.id.planId = :planId")
    List<PlanEntitlementEntity> findByPlanId(@Param("planId") UUID planId);
}
