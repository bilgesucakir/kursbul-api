package com.kursbul.api.repository.attendance;

import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceEntryId;
import com.kursbul.api.entity.student.StudentEntity;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link AttendanceEntryEntity}. */
public interface AttendanceEntryRepository extends JpaRepository<AttendanceEntryEntity, AttendanceEntryId> {

    @EntityGraph(attributePaths = {"student"})
    @Query("select e from AttendanceEntryEntity e where e.session.id = :sessionId")
    List<AttendanceEntryEntity> findOfSession(@Param("sessionId") UUID sessionId);

    /** The entries of many sessions with their students (the export), no N+1. */
    @EntityGraph(attributePaths = {"student", "session"})
    @Query("select e from AttendanceEntryEntity e where e.session.id in :sessionIds")
    List<AttendanceEntryEntity> findOfSessions(@Param("sessionIds") Collection<UUID> sessionIds);

    /** How many rows an export of the range would have (checked before anything is loaded). */
    @Query("select count(e) from AttendanceEntryEntity e where e.session.course.id = :courseId and e.session.heldAt >= :from and e.session.heldAt < :to")
    long countInRange(@Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to);

    /** The same for all courses of a provider (the provider-wide export). */
    @Query("select count(e) from AttendanceEntryEntity e where e.session.course.provider.id = :providerId and e.session.heldAt >= :from and e.session.heldAt < :to")
    long countInRangeOfProvider(@Param("providerId") UUID providerId, @Param("from") Instant from, @Param("to") Instant to);

    /**
     * The roster of a course on a day (doc 32): the students with an enrolment open on that day, start date on or before it and no end date
     * or an end date on or after it. Every student once, whatever the number of enrolments.
     */
    @Query("select distinct s from CourseEnrolmentEntity e join e.student s where e.course.id = :courseId and e.startDate <= :day "
            + "and (e.endDate is null or e.endDate >= :day)")
    List<StudentEntity> rosterOn(@Param("courseId") UUID courseId, @Param("day") LocalDate day);

    // ---------------------------------------------------------------- one student's marks and the summaries

    /** The marks of a student in all courses of the provider in [from, to), with session and course (the student attendance list). */
    @Query(value = "select e from AttendanceEntryEntity e join fetch e.session s join fetch s.course c "
            + "where e.student.id = :studentId and c.provider.id = :providerId and s.heldAt >= :from and s.heldAt < :to",
            countQuery = "select count(e) from AttendanceEntryEntity e where e.student.id = :studentId and e.session.course.provider.id = :providerId "
                    + "and e.session.heldAt >= :from and e.session.heldAt < :to")
    Page<AttendanceEntryEntity> findPageOfStudent(@Param("studentId") UUID studentId, @Param("providerId") UUID providerId, @Param("from") Instant from,
                                                  @Param("to") Instant to, Pageable pageable);

    /** The same limited to one course (the course must be checked to be the provider's before). */
    @Query(value = "select e from AttendanceEntryEntity e join fetch e.session s join fetch s.course c "
            + "where e.student.id = :studentId and c.id = :courseId and s.heldAt >= :from and s.heldAt < :to",
            countQuery = "select count(e) from AttendanceEntryEntity e where e.student.id = :studentId and e.session.course.id = :courseId "
                    + "and e.session.heldAt >= :from and e.session.heldAt < :to")
    Page<AttendanceEntryEntity> findPageOfStudentInCourse(@Param("studentId") UUID studentId, @Param("courseId") UUID courseId, @Param("from") Instant from,
                                                          @Param("to") Instant to, Pageable pageable);

    /** Rows of (course id, student id, held at, present) of the provider's courses that are paid per lesson, from {@code from} on (doc 33 section 8a). */
    @Query("select c.id, e.student.id, s.heldAt, e.present from AttendanceEntryEntity e join e.session s join s.course c where c.provider.id = :providerId "
            + "and c.billingPeriod = com.kursbul.api.entity.course.enums.BillingPeriod.PER_SESSION and s.heldAt >= :from")
    List<Object[]> lessonMarksOfProvider(@Param("providerId") UUID providerId, @Param("from") Instant from);

    /** One row (marks, present marks) of a student over all courses of the provider. */
    @Query("select count(e), coalesce(sum(case when e.present = true then 1 else 0 end), 0) from AttendanceEntryEntity e "
            + "where e.student.id = :studentId and e.session.course.provider.id = :providerId and e.session.heldAt >= :from and e.session.heldAt < :to")
    List<Object[]> countsOfStudent(@Param("studentId") UUID studentId, @Param("providerId") UUID providerId, @Param("from") Instant from, @Param("to") Instant to);

    /** One row (marks, present marks) of a student in one course. */
    @Query("select count(e), coalesce(sum(case when e.present = true then 1 else 0 end), 0) from AttendanceEntryEntity e "
            + "where e.student.id = :studentId and e.session.course.id = :courseId and e.session.heldAt >= :from and e.session.heldAt < :to")
    List<Object[]> countsOfStudentInCourse(@Param("studentId") UUID studentId, @Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to);

    /** One row (marks, present marks) of all students of a course. */
    @Query("select count(e), coalesce(sum(case when e.present = true then 1 else 0 end), 0) from AttendanceEntryEntity e "
            + "where e.session.course.id = :courseId and e.session.heldAt >= :from and e.session.heldAt < :to")
    List<Object[]> countsOfCourse(@Param("courseId") UUID courseId, @Param("from") Instant from, @Param("to") Instant to);

    /** Rows of (session id, present) of one student for a page of sessions (the course list filtered by a student). */
    @Query("select e.session.id, e.present from AttendanceEntryEntity e where e.student.id = :studentId and e.session.id in :ids")
    List<Object[]> presenceOfStudent(@Param("studentId") UUID studentId, @Param("ids") Collection<UUID> ids);
}
