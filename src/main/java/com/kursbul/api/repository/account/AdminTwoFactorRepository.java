package com.kursbul.api.repository.account;

import com.kursbul.api.entity.account.AdminTwoFactorEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link AdminTwoFactorEntity}. */
public interface AdminTwoFactorRepository extends JpaRepository<AdminTwoFactorEntity, UUID> {

    /** Row lock: two parallel requests with the same code cannot both pass. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from AdminTwoFactorEntity t where t.accountId = :accountId")
    Optional<AdminTwoFactorEntity> findForUpdate(@Param("accountId") UUID accountId);

    boolean existsByAccountIdAndConfirmedAtIsNotNull(UUID accountId);
}
