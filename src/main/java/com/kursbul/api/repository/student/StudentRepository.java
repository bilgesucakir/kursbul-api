package com.kursbul.api.repository.student;

import com.kursbul.api.entity.student.StudentEntity;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link StudentEntity}. A student is always looked up together with the provider of the path (another provider's is a 404). */
public interface StudentRepository extends JpaRepository<StudentEntity, UUID>, JpaSpecificationExecutor<StudentEntity> {

    Optional<StudentEntity> findByIdAndProvider_Id(UUID id, UUID providerId);

    /** Candidates for "the same student" when an application is accepted (the names are compared folded in the service). */
    List<StudentEntity> findByProvider_IdAndLinkedAccount_IdAndBirthDate(UUID providerId, UUID accountId, LocalDate birthDate);

    /**
     * The students of the provider that may be the person of a pending join (doc 31): the same folded first and last name and birth date, or the
     * same guardian phone, or the account's email as the guardian's or the student's email. An empty phone or email never matches. At most 10.
     */
    @Query(nativeQuery = true, value = "select s.id from student s where s.provider_id = :providerId and ("
            + "(s.birth_date = :birthDate and fold_tr(s.first_name) = fold_tr(:firstName) and fold_tr(s.last_name) = fold_tr(:lastName)) "
            + "or (:phone <> '' and s.guardian_phone = :phone) "
            + "or (:email <> '' and (lower(s.guardian_email) = :email or lower(s.student_email) = :email))) "
            + "order by s.created_at, s.id limit 10")
    List<UUID> findSuggestedIds(@Param("providerId") UUID providerId, @Param("birthDate") LocalDate birthDate, @Param("firstName") String firstName,
                                @Param("lastName") String lastName, @Param("phone") String phone, @Param("email") String email);
}
