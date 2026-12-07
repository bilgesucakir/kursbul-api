package com.kursbul.api.repository.coursespace;

import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.coursespace.CourseEventEntity;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link CourseEventEntity}. "Upcoming" means not over yet: the end time, or the start when
 * there is no end, is not before the moment. Callers pass the sort.
 */
public interface CourseEventRepository extends JpaRepository<CourseEventEntity, UUID> {

    @Query("select e from CourseEventEntity e where e.course.id = :courseId and coalesce(e.endsAt, e.startsAt) >= :now")
    Page<CourseEventEntity> findUpcoming(@Param("courseId") UUID courseId, @Param("now") Instant now, Pageable pageable);

    @Query("select e from CourseEventEntity e where e.course.id = :courseId and coalesce(e.endsAt, e.startsAt) < :now")
    Page<CourseEventEntity> findPast(@Param("courseId") UUID courseId, @Param("now") Instant now, Pageable pageable);

    /** The staff side: foreign course or foreign provider means "not found". */
    Optional<CourseEventEntity> findByIdAndCourse_IdAndCourse_Provider_Id(UUID id, UUID courseId, UUID providerId);

    /** The member side (the membership of the account is checked before). */
    Optional<CourseEventEntity> findByIdAndCourse_Id(UUID id, UUID courseId);

    /** Kurslarım "Upcoming events": the events of every course where the account has an application in the given status (once per event, whatever the number of children). */
    @EntityGraph(attributePaths = {"course"})
    @Query("select e from CourseEventEntity e where (e.course.id in "
            + "(select a.course.id from ApplicationEntity a where a.account.id = :accountId and a.status = :status) "
            + "or e.course.id in (select en.course.id from CourseEnrolmentEntity en where en.student.linkedAccount.id = :accountId and en.endDate is null)) "
            + "and coalesce(e.endsAt, e.startsAt) >= :from")
    Page<CourseEventEntity> findOfMemberCourses(@Param("accountId") UUID accountId, @Param("status") ApplicationStatus status,
                                                @Param("from") Instant from, Pageable pageable);
}
