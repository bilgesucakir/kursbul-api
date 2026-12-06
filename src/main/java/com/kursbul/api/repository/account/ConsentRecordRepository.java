package com.kursbul.api.repository.account;

import com.kursbul.api.entity.account.ConsentRecordEntity;
import com.kursbul.api.entity.account.enums.ConsentType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link ConsentRecordEntity}. */
public interface ConsentRecordRepository extends JpaRepository<ConsentRecordEntity, UUID> {

    /** The newest account-level consent (application_id null) of the type. */
    Optional<ConsentRecordEntity> findFirstByAccount_IdAndApplicationIsNullAndConsentTypeOrderByGivenAtDesc(UUID accountId, ConsentType type);

    /** The consents of the type of one application that are still active (not withdrawn). */
    List<ConsentRecordEntity> findByApplication_IdAndConsentTypeAndWithdrawnAtIsNull(UUID applicationId, ConsentType type);
}
