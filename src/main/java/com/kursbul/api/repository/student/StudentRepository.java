package com.kursbul.api.repository.student;

import com.kursbul.api.entity.student.StudentEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Spring Data repository for {@link StudentEntity}. A student is always looked up together with the provider of the path (another provider's is a 404). */
public interface StudentRepository extends JpaRepository<StudentEntity, UUID>, JpaSpecificationExecutor<StudentEntity> {

    Optional<StudentEntity> findByIdAndProvider_Id(UUID id, UUID providerId);

    /** Candidates for "the same student" when an application is accepted (the names are compared folded in the service). */
    List<StudentEntity> findByProvider_IdAndLinkedAccount_IdAndBirthDate(UUID providerId, UUID accountId, LocalDate birthDate);
}
