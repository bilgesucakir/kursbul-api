package com.kursbul.api.repository.attendance;

import com.kursbul.api.entity.attendance.AttendanceEntryEntity;
import com.kursbul.api.entity.attendance.AttendanceEntryId;
import com.kursbul.api.entity.student.StudentEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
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
    long countInRange(@Param("courseId") UUID courseId, @Param("from") java.time.Instant from, @Param("to") java.time.Instant to);

    /**
     * The roster of a course on a day (doc 32): the students with an enrolment open on that day, start date on or before it and no end date
     * or an end date on or after it. Every student once, whatever the number of enrolments.
     */
    @Query("select distinct s from CourseEnrolmentEntity e join e.student s where e.course.id = :courseId and e.startDate <= :day "
            + "and (e.endDate is null or e.endDate >= :day)")
    List<StudentEntity> rosterOn(@Param("courseId") UUID courseId, @Param("day") LocalDate day);
}
