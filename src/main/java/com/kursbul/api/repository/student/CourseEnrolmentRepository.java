package com.kursbul.api.repository.student;

import com.kursbul.api.entity.student.CourseEnrolmentEntity;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link CourseEnrolmentEntity}. Keep it minimal: only what the student features need. */
public interface CourseEnrolmentRepository extends JpaRepository<CourseEnrolmentEntity, UUID> {

    /** The places taken in a course (capacity, doc 30): the open enrolments, whatever their source. */
    long countByCourse_IdAndEndDateIsNull(UUID courseId);

    boolean existsByCourse_Id(UUID courseId);

    Optional<CourseEnrolmentEntity> findByCourse_IdAndStudent_IdAndEndDateIsNull(UUID courseId, UUID studentId);

    /** The open enrolment that an application opened (ended again when the application ends). */
    Optional<CourseEnrolmentEntity> findByApplication_IdAndEndDateIsNull(UUID applicationId);

    Optional<CourseEnrolmentEntity> findByIdAndStudent_Id(UUID id, UUID studentId);

    @EntityGraph(attributePaths = {"course"})
    List<CourseEnrolmentEntity> findByStudent_IdOrderByStartDateDescIdDesc(UUID studentId);

    @EntityGraph(attributePaths = {"course"})
    List<CourseEnrolmentEntity> findByStudent_IdAndEndDateIsNull(UUID studentId);

    /** Course space access (doc 20, doc 31): does an account linked to a student of this course have an open enrolment there? */
    @Query("select count(e) > 0 from CourseEnrolmentEntity e where e.course.id = :courseId and e.endDate is null and e.student.linkedAccount.id = :accountId")
    boolean existsOpenOfLinkedAccount(@Param("courseId") UUID courseId, @Param("accountId") UUID accountId);

    /** Kurslarım (doc 19, doc 31): the open enrolments of the students linked to the account, with course, provider and student. The same rule as {@link #existsOpenOfLinkedAccount}. */
    @Query("select e from CourseEnrolmentEntity e join fetch e.course c join fetch c.provider join fetch e.student s where e.endDate is null and s.linkedAccount.id = :accountId")
    List<CourseEnrolmentEntity> findOpenOfLinkedAccount(@Param("accountId") UUID accountId);

    /** The active accounts linked to a student with an open enrolment in the course (to notify them, each once). */
    @Query("select distinct e.student.linkedAccount.id from CourseEnrolmentEntity e where e.course.id = :courseId and e.endDate is null "
            + "and e.student.linkedAccount.status = com.kursbul.api.entity.account.enums.AccountStatus.ACTIVE")
    List<UUID> findOpenLinkedAccountIds(@Param("courseId") UUID courseId);

    /** The enrolments of a course whose start is on or before {@code startBefore} and that have no end or end on or after {@code endAfter}, with their students (dues: a superset, the service narrows it per period). */
    @EntityGraph(attributePaths = {"student"})
    @Query("select e from CourseEnrolmentEntity e where e.course.id = :courseId and e.startDate <= :startBefore and (e.endDate is null or e.endDate >= :endAfter) order by e.startDate, e.id")
    List<CourseEnrolmentEntity> findOverlapping(@Param("courseId") UUID courseId, @Param("startBefore") java.time.LocalDate startBefore, @Param("endAfter") java.time.LocalDate endAfter);

    /** All enrolments of some students in one course (dues), newest start first, with the students. */
    @EntityGraph(attributePaths = {"student"})
    @Query("select e from CourseEnrolmentEntity e where e.course.id = :courseId and e.student.id in :studentIds order by e.startDate desc, e.id desc")
    List<CourseEnrolmentEntity> findOfStudents(@Param("courseId") UUID courseId, @Param("studentIds") Collection<UUID> studentIds);

    /** The open enrolments of a page of students, with their courses (no N+1 in the list). */
    @Query("select e from CourseEnrolmentEntity e join fetch e.course where e.student.id in :studentIds and e.endDate is null order by e.startDate, e.id")
    List<CourseEnrolmentEntity> findOpenOf(@Param("studentIds") Collection<UUID> studentIds);

    /** The students with an open enrolment in the course (equipment: "give to a whole course"), each once. */
    @Query("select distinct e.student from CourseEnrolmentEntity e where e.course.id = :courseId and e.endDate is null")
    List<com.kursbul.api.entity.student.StudentEntity> findOpenStudents(@Param("courseId") UUID courseId);

    /**
     * The enrolments of a course that are open on {@code today} (start on or before, no end or an end on or after) of ACTIVE students, with the student
     * and the linked account (the dues reminder job, doc 33 section 17). Newest start first.
     */
    @Query("select e from CourseEnrolmentEntity e join fetch e.student s left join fetch s.linkedAccount "
            + "where e.course.id = :courseId and s.status = com.kursbul.api.entity.student.enums.StudentStatus.ACTIVE and e.startDate <= :today "
            + "and (e.endDate is null or e.endDate >= :today) order by e.startDate desc, e.id")
    List<CourseEnrolmentEntity> findOpenOfActiveStudents(@Param("courseId") UUID courseId, @Param("today") java.time.LocalDate today);

    /** The open enrolments in one course of the students linked to the account (the member side of attendance and dues), with the student, by student name. */
    @Query("select e from CourseEnrolmentEntity e join fetch e.student s where e.course.id = :courseId and e.endDate is null and s.linkedAccount.id = :accountId "
            + "order by s.firstName, s.lastName, s.id")
    List<CourseEnrolmentEntity> findOpenOfLinkedAccountInCourse(@Param("courseId") UUID courseId, @Param("accountId") UUID accountId);
}
