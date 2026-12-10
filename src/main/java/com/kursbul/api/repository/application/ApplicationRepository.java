package com.kursbul.api.repository.application;

import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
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
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link ApplicationEntity}. Every lookup of one application is scoped by its parent (account or provider). */
public interface ApplicationRepository extends JpaRepository<ApplicationEntity, UUID>, JpaSpecificationExecutor<ApplicationEntity> {

    /** Applications to a course (any status). A course that has some cannot be deleted. */
    long countByCourse_Id(UUID courseId);

    /** The applicant side: an application is always looked up together with the account of the path (another account's is a 404). */
    Optional<ApplicationEntity> findByIdAndAccount_Id(UUID id, UUID accountId);

    /**
     * Sets {@code provider_seen_at} the first time any manager opens the application (doc 19). One conditional statement: the
     * second manager and a double request change nothing, so it is set exactly once. It does not touch {@code version} or
     * {@code updated_at}, so a manager who opened the page can still send the version he read. Nobody is stored as "who".
     */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = "update application set provider_seen_at = :at where id = :id and provider_seen_at is null")
    int markSeenByProvider(@Param("id") UUID id, @Param("at") Instant at);

    /** The "new" badge per course: applications no manager has opened yet, grouped by course (rows of {@code [courseId, count]}; courses with none are absent). */
    @Query("select a.course.id, count(a) from ApplicationEntity a where a.course.id in :courseIds and a.providerSeenAt is null group by a.course.id")
    List<Object[]> countUnseenByCourse(@Param("courseIds") Collection<UUID> courseIds);

    /** The provider side: an application is always looked up together with the provider of the path (another provider's is a 404). */
    Optional<ApplicationEntity> findByIdAndCourse_Provider_Id(UUID id, UUID providerId);

    /** Applications an account made since a moment (the daily limit; every status counts). */
    long countByAccount_IdAndSubmittedAtAfter(UUID accountId, Instant since);

    /** Candidates for the "same applicant" check (names are compared folded in the service, the unique index is the last guard). */
    List<ApplicationEntity> findByCourse_IdAndAccount_IdAndApplicantBirthDateAndStatusIn(UUID courseId, UUID accountId,
                                                                                        LocalDate birthDate, Collection<ApplicationStatus> statuses);

    /** Is the account a member of the course space (an application in this status, normally ACCEPTED)? */
    boolean existsByAccount_IdAndCourse_IdAndStatus(UUID accountId, UUID courseId, ApplicationStatus status);

    /** The applicant list export (doc 24): the applications of a course in the given statuses, oldest first. */
    List<ApplicationEntity> findByCourse_IdAndStatusInOrderBySubmittedAtAscIdAsc(UUID courseId, Collection<ApplicationStatus> statuses);

    /** The member list of the staff side (the caller has already checked that the provider owns the course). */
    Page<ApplicationEntity> findByCourse_IdAndStatus(UUID courseId, ApplicationStatus status, Pageable pageable);

    /** The accounts to notify: each active account once, however many accepted children it has in the course. */
    @Query("select distinct a.account.id from ApplicationEntity a where a.course.id = :courseId and a.status = :status "
            + "and a.account.status = com.kursbul.api.entity.account.enums.AccountStatus.ACTIVE")
    List<UUID> findMemberAccountIds(@Param("courseId") UUID courseId, @Param("status") ApplicationStatus status);

    /** Lists load the course with the page (no N+1). */
    @Override
    @EntityGraph(attributePaths = {"course"})
    Page<ApplicationEntity> findAll(Specification<ApplicationEntity> spec, Pageable pageable);

    /** The accounts with a not-yet-ended application to a course of the provider (to tell them when the provider is deleted). */
    @Query("select distinct a.account.id from ApplicationEntity a where a.course.provider.id = :providerId and a.status in :statuses")
    List<UUID> findAccountIdsWithApplicationsAt(@Param("providerId") UUID providerId, @Param("statuses") Collection<ApplicationStatus> statuses);

    /** Deletes every application to the provider's courses; health and consent rows go with them (database cascade). */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ApplicationEntity a where a.course.id in (select c.id from CourseEntity c where c.provider.id = :providerId)")
    int deleteAllOfProvider(@Param("providerId") UUID providerId);
}
