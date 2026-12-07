package com.kursbul.api.repository.account;

import com.kursbul.api.entity.account.AdminRecoveryCodeEntity;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link AdminRecoveryCodeEntity}. */
public interface AdminRecoveryCodeRepository extends JpaRepository<AdminRecoveryCodeEntity, UUID> {

    /** An unused code with this hash, row-locked so a code is used once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AdminRecoveryCodeEntity> findByAccountIdAndCodeHashAndUsedAtIsNull(UUID accountId, String codeHash);

    long countByAccountIdAndUsedAtIsNull(UUID accountId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AdminRecoveryCodeEntity c where c.accountId = :accountId")
    int deleteAllFor(@Param("accountId") UUID accountId);
}
