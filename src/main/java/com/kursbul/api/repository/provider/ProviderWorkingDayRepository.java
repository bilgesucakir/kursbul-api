package com.kursbul.api.repository.provider;

import com.kursbul.api.entity.provider.ProviderWorkingDayEntity;
import com.kursbul.api.entity.provider.ProviderWorkingDayId;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link ProviderWorkingDayEntity}. */
public interface ProviderWorkingDayRepository extends JpaRepository<ProviderWorkingDayEntity, ProviderWorkingDayId> {

    @Query("select d from ProviderWorkingDayEntity d where d.id.providerId = :providerId order by d.id.dayOfWeek")
    List<ProviderWorkingDayEntity> findByProviderId(@Param("providerId") UUID providerId);
}
