package com.kursbul.api.repository.coursejoin;

import com.kursbul.api.entity.coursejoin.CourseJoinEntity;
import com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link CourseJoinEntity}. Every lookup of one join is scoped by its parent (account or provider). */
public interface CourseJoinRepository extends JpaRepository<CourseJoinEntity, UUID>, JpaSpecificationExecutor<CourseJoinEntity> {

    /** The user side: a join is always looked up together with the account of the path (another account's is a 404). */
    Optional<CourseJoinEntity> findByIdAndAccount_Id(UUID id, UUID accountId);

    /** The user side with a row lock (withdraw races with accept and expiry). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from CourseJoinEntity j where j.id = :id and j.account.id = :accountId")
    Optional<CourseJoinEntity> findOfAccountForUpdate(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** The kurum side: always together with the provider of the path (another provider's is a 404). */
    @EntityGraph(attributePaths = {"course", "account"})
    Optional<CourseJoinEntity> findByIdAndCourse_Provider_Id(UUID id, UUID providerId);

    /** The kurum side with a row lock: two members cannot accept or reject the same join twice. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from CourseJoinEntity j where j.id = :id and j.course.provider.id = :providerId")
    Optional<CourseJoinEntity> findOfProviderForUpdate(@Param("id") UUID id, @Param("providerId") UUID providerId);

    /** Joins an account made since a moment (the daily limit; every status counts). */
    long countByAccount_IdAndCreatedAtAfter(UUID accountId, Instant since);

    /** Candidates for the "same student" check (names are compared folded in the service, the unique index is the last guard). */
    List<CourseJoinEntity> findByCourse_IdAndAccount_IdAndStudentBirthDateAndStatus(UUID courseId, UUID accountId, LocalDate birthDate,
                                                                                    CourseJoinStatus status);

    /** The badge: pending joins of the provider that have not run out ({@code createdAt} after the cutoff). */
    @Query("select count(j) from CourseJoinEntity j where j.course.provider.id = :providerId and j.status = com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus.PENDING "
            + "and j.createdAt > :cutoff")
    long countPending(@Param("providerId") UUID providerId, @Param("cutoff") Instant cutoff);

    /** The badge per course: pending joins that have not run out, grouped by course (rows of {@code [courseId, count]}; courses with none are absent). */
    @Query("select j.course.id, count(j) from CourseJoinEntity j where j.course.id in :courseIds and j.status = com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus.PENDING "
            + "and j.createdAt > :cutoff group by j.course.id")
    List<Object[]> countPendingByCourse(@Param("courseIds") Collection<UUID> courseIds, @Param("cutoff") Instant cutoff);

    /** The badge of one course of the provider (same rule as {@link #countPending}). */
    @Query("select count(j) from CourseJoinEntity j where j.course.id = :courseId and j.status = com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus.PENDING "
            + "and j.createdAt > :cutoff")
    long countPendingOfCourse(@Param("courseId") UUID courseId, @Param("cutoff") Instant cutoff);

    /** The expiry job: the oldest unanswered joins first. */
    @EntityGraph(attributePaths = {"course", "course.provider", "account"})
    @Query("select j from CourseJoinEntity j where j.status = com.kursbul.api.entity.coursejoin.enums.CourseJoinStatus.PENDING and j.createdAt <= :cutoff "
            + "order by j.createdAt, j.id")
    List<CourseJoinEntity> findExpirable(@Param("cutoff") Instant cutoff, Pageable pageable);

    /** Final joins that were never accepted, older than the retention period (KVKK clean-up). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from CourseJoinEntity j where j.status in :statuses and j.updatedAt < :cutoff")
    int deleteEndedBefore(@Param("statuses") Collection<CourseJoinStatus> statuses, @Param("cutoff") Instant cutoff);

    @Override
    @EntityGraph(attributePaths = {"course", "course.provider", "account"})
    Page<CourseJoinEntity> findAll(Specification<CourseJoinEntity> spec, Pageable pageable);
}
