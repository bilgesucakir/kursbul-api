package com.kursbul.api.repository.attendance;

import com.kursbul.api.entity.attendance.AttendanceSessionEntity;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link AttendanceSessionEntity}. A session is always looked up together with its course and the provider of the path. */
public interface AttendanceSessionRepository extends JpaRepository<AttendanceSessionEntity, UUID> {

    @Query("select s from AttendanceSessionEntity s where s.id = :id and s.course.id = :courseId and s.course.provider.id = :providerId")
    Optional<AttendanceSessionEntity> findOfCourse(@Param("id") UUID id, @Param("courseId") UUID courseId, @Param("providerId") UUID providerId);

    boolean existsByCourse_IdAndHeldAt(UUID courseId, Instant heldAt);

    /** The yoklama of a course that holds this time (to tell the client which one when a second one is refused). */
    Optional<AttendanceSessionEntity> findByCourse_IdAndHeldAt(UUID courseId, Instant heldAt);

    /** The yoklamas of one course in [from, to), newest first (the page query; the people behind created / updated by are fetched with it). */
    @EntityGraph(attributePaths = {"createdBy", "updatedBy"})
    @Query(value = "select s from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to",
            countQuery = "select count(s) from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to")
    Page<AttendanceSessionEntity> findPage(@Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to, Pageable pageable);

    /** Like {@link #findPage}, only the yoklamas that hold a mark (present or absent) of the student. */
    @EntityGraph(attributePaths = {"createdBy", "updatedBy"})
    @Query(value = "select s from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to "
            + "and exists (select 1 from AttendanceEntryEntity e where e.session = s and e.student.id = :studentId)",
            countQuery = "select count(s) from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to "
                    + "and exists (select 1 from AttendanceEntryEntity e where e.session = s and e.student.id = :studentId)")
    Page<AttendanceSessionEntity> findPageOfStudent(@Param("courseId") UUID courseId, @Param("studentId") UUID studentId, @Param("from") Instant from,
                                                    @Param("to") Instant to, Pageable pageable);

    /** How many yoklamas a course has in [from, to) (the course summary). */
    @Query("select count(s) from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to")
    long countInRange(@Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to);

    /** How many yoklamas a provider has, over all its courses. */
    long countByCourse_Provider_Id(UUID providerId);

    /** The export range, oldest first. */
    @Query("select s from AttendanceSessionEntity s where s.course.id = :courseId and s.heldAt >= :from and s.heldAt < :to order by s.heldAt, s.id")
    List<AttendanceSessionEntity> findInRange(@Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to);

    /** The export range of all courses of a provider, oldest first (the courses are fetched with them for the course column). */
    @Query("select s from AttendanceSessionEntity s join fetch s.course c where c.provider.id = :providerId and s.heldAt >= :from and s.heldAt < :to "
            + "order by s.heldAt, s.id")
    List<AttendanceSessionEntity> findInRangeOfProvider(@Param("providerId") UUID providerId, @Param("from") Instant from, @Param("to") Instant to);

    /** Rows of (session id, present count, entry count) for a page of sessions. */
    @Query("select e.session.id, sum(case when e.present = true then 1 else 0 end), count(e) from AttendanceEntryEntity e "
            + "where e.session.id in :ids group by e.session.id")
    List<Object[]> countsOf(@Param("ids") Collection<UUID> ids);
}
