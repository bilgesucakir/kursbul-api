package com.kursbul.api.repository.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link DuesPaymentEntity}. A record is always looked up together with its course and the provider of the path. */
public interface DuesPaymentRepository extends JpaRepository<DuesPaymentEntity, UUID>, JpaSpecificationExecutor<DuesPaymentEntity> {

    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.id = :id and d.course.id = :courseId and d.course.provider.id = :providerId")
    Optional<DuesPaymentEntity> findOfCourse(@Param("id") UUID id, @Param("courseId") UUID courseId, @Param("providerId") UUID providerId);

    /** The records (any status) of a course with this billing period and a period start in [lo, hi], oldest first: the list of "a period". */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId and d.billingPeriod = :billing and d.periodStart >= :lo and d.periodStart <= :hi "
            + "order by d.paidOn, d.createdAt, d.id")
    List<DuesPaymentEntity> findInRange(@Param("courseId") UUID courseId, @Param("billing") BillingPeriod billing, @Param("lo") LocalDate lo,
                                        @Param("hi") LocalDate hi);

    /** The records (any status) of the terms of a course that share a day with [lo, hi], oldest first. A term without a stored end is its start only. */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId and d.billingPeriod = com.kursbul.api.entity.course.enums.BillingPeriod.PER_TERM "
            + "and d.periodStart <= :hi and coalesce(d.periodEnd, d.periodStart) >= :lo order by d.paidOn, d.createdAt, d.id")
    List<DuesPaymentEntity> findTerms(@Param("courseId") UUID courseId, @Param("lo") LocalDate lo, @Param("hi") LocalDate hi);

    /** Does the student have a RECORDED term that shares a day with [lo, hi]? */
    @Query("select count(d) > 0 from DuesPaymentEntity d where d.course.id = :courseId and d.student.id = :studentId "
            + "and d.billingPeriod = com.kursbul.api.entity.course.enums.BillingPeriod.PER_TERM "
            + "and d.periodStart <= :hi and coalesce(d.periodEnd, d.periodStart) >= :lo and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED")
    boolean hasTerm(@Param("courseId") UUID courseId, @Param("studentId") UUID studentId, @Param("lo") LocalDate lo, @Param("hi") LocalDate hi);

    /** The students (of the given ones) that have a RECORDED record with this billing period and a period start in [lo, hi]. */
    @Query("select distinct d.student.id from DuesPaymentEntity d where d.course.id = :courseId and d.student.id in :studentIds "
            + "and d.billingPeriod = :billing and d.periodStart >= :lo and d.periodStart <= :hi "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED")
    List<UUID> findRecordedStudentIds(@Param("courseId") UUID courseId, @Param("studentIds") Collection<UUID> studentIds,
                                      @Param("billing") BillingPeriod billing, @Param("lo") LocalDate lo, @Param("hi") LocalDate hi);

    /** A student's history across the courses of the provider (cancelled ones too), newest period first. */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query(value = "select d from DuesPaymentEntity d where d.student.id = :studentId and d.student.provider.id = :providerId",
            countQuery = "select count(d) from DuesPaymentEntity d where d.student.id = :studentId and d.student.provider.id = :providerId")
    Page<DuesPaymentEntity> findHistory(@Param("studentId") UUID studentId, @Param("providerId") UUID providerId, Pageable pageable);

    long countByStudent_Id(UUID studentId);

    /**
     * Totals of the RECORDED records of a provider that were paid in [from, to], per billing period and period start: rows of (billing period,
     * period start, count, sum). Cancelled records are not counted.
     */
    @Query("select d.billingPeriod, d.periodStart, count(d), sum(d.amount) from DuesPaymentEntity d where d.course.provider.id = :providerId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.paidOn >= :from and d.paidOn <= :to "
            + "group by d.billingPeriod, d.periodStart order by d.periodStart, d.billingPeriod")
    List<Object[]> totalsOfProvider(@Param("providerId") UUID providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select d.billingPeriod, d.periodStart, count(d), sum(d.amount) from DuesPaymentEntity d where d.course.id = :courseId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.paidOn >= :from and d.paidOn <= :to "
            + "group by d.billingPeriod, d.periodStart order by d.periodStart, d.billingPeriod")
    List<Object[]> totalsOfCourse(@Param("courseId") UUID courseId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** How many rows an export would have (checked before anything is loaded). Any status. */
    @Query("select count(d) from DuesPaymentEntity d where d.course.provider.id = :providerId and d.paidOn >= :from and d.paidOn <= :to")
    long countOfProvider(@Param("providerId") UUID providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @Query("select count(d) from DuesPaymentEntity d where d.course.id = :courseId and d.paidOn >= :from and d.paidOn <= :to")
    long countOfCourse(@Param("courseId") UUID courseId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** The export rows of a provider, any status, oldest payment first. */
    @EntityGraph(attributePaths = {"student", "course"})
    @Query("select d from DuesPaymentEntity d where d.course.provider.id = :providerId and d.paidOn >= :from and d.paidOn <= :to "
            + "order by d.paidOn, d.periodStart, d.id")
    List<DuesPaymentEntity> exportOfProvider(@Param("providerId") UUID providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    @EntityGraph(attributePaths = {"student", "course"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId and d.paidOn >= :from and d.paidOn <= :to "
            + "order by d.paidOn, d.periodStart, d.id")
    List<DuesPaymentEntity> exportOfCourse(@Param("courseId") UUID courseId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** The RECORDED records of the monthly courses of a provider for the months that start in [lo, hi], whenever they were paid (the page "Öğrenci ve ay"). */
    @EntityGraph(attributePaths = {"student", "course"})
    @Query("select d from DuesPaymentEntity d where d.course.provider.id = :providerId and d.course.billingPeriod = :billing and d.billingPeriod = :billing "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.periodStart >= :lo and d.periodStart <= :hi")
    List<DuesPaymentEntity> recordedOfProvider(@Param("providerId") UUID providerId, @Param("billing") BillingPeriod billing, @Param("lo") LocalDate lo,
                                               @Param("hi") LocalDate hi);

    /** The enrolments of a provider in the courses with this billing period that were open on some day in [lo, hi]. */
    @Query("select e from com.kursbul.api.entity.student.CourseEnrolmentEntity e join fetch e.student s join fetch e.course c "
            + "where c.provider.id = :providerId and c.billingPeriod = :billing and e.startDate <= :hi and (e.endDate is null or e.endDate >= :lo)")
    List<com.kursbul.api.entity.student.CourseEnrolmentEntity> enrolmentsOfProvider(@Param("providerId") UUID providerId, @Param("billing") BillingPeriod billing,
                                                                                    @Param("lo") LocalDate lo, @Param("hi") LocalDate hi);

    // ---------------------------------------------------------------- free course list, per-course totals, paid-until view

    /** All records (any status) of a course, newest period first (the list of a course that became free and was asked without a period). */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId order by d.periodStart desc, d.paidOn desc, d.createdAt desc, d.id")
    List<DuesPaymentEntity> findAllOfCourse(@Param("courseId") UUID courseId);

    /** A superset of the records whose own period may hold a date: period starts in [lo, hi], any billing period and status, newest period first. The service narrows it. */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId and d.periodStart >= :lo and d.periodStart <= :hi "
            + "order by d.periodStart desc, d.paidOn desc, d.createdAt desc, d.id")
    List<DuesPaymentEntity> findStartingBetween(@Param("courseId") UUID courseId, @Param("lo") LocalDate lo, @Param("hi") LocalDate hi);

    /** The totals of the provider split per course: rows of (course id, course name, count, sum), RECORDED records paid in [from, to], by course name. */
    @Query("select d.course.id, d.course.name, count(d), sum(d.amount) from DuesPaymentEntity d where d.course.provider.id = :providerId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.paidOn >= :from and d.paidOn <= :to "
            + "group by d.course.id, d.course.name order by d.course.name, d.course.id")
    List<Object[]> totalsPerCourse(@Param("providerId") UUID providerId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    /**
     * The paid-until view: rows of (course id, student id, latest period start, latest payment date, latest stored term end) of the RECORDED records of the provider that were
     * made with the billing period the course has now (a record from before a billing change is ignored).
     */
    @Query("select d.course.id, d.student.id, max(d.periodStart), max(d.paidOn), max(coalesce(d.periodEnd, d.periodStart)) from DuesPaymentEntity d where d.course.provider.id = :providerId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.billingPeriod = d.course.billingPeriod "
            + "group by d.course.id, d.student.id")
    List<Object[]> lastPaidOfProvider(@Param("providerId") UUID providerId);

    /**
     * Rows of (course id, student id) of the courses of the provider that have this billing period now and a RECORDED record made with it whose period start
     * is in [lo, hi]: the students whose period of today is recorded.
     */
    @Query("select distinct d.course.id, d.student.id from DuesPaymentEntity d where d.course.provider.id = :providerId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.billingPeriod = :billing and d.course.billingPeriod = :billing "
            + "and d.periodStart >= :lo and d.periodStart <= :hi")
    List<Object[]> recordedPairs(@Param("providerId") UUID providerId, @Param("billing") BillingPeriod billing, @Param("lo") LocalDate lo,
                                 @Param("hi") LocalDate hi);

    /** Rows of (course id, student id, lesson day) of the RECORDED lessons of the provider's courses that are paid per lesson now, from {@code lo} on. */
    @Query("select d.course.id, d.student.id, d.periodStart from DuesPaymentEntity d where d.course.provider.id = :providerId "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED and d.periodStart >= :lo "
            + "and d.billingPeriod = com.kursbul.api.entity.course.enums.BillingPeriod.PER_SESSION and d.course.billingPeriod = d.billingPeriod")
    List<Object[]> recordedLessons(@Param("providerId") UUID providerId, @Param("lo") LocalDate lo);

    /** The enrolments open on {@code today} of ACTIVE students in the courses of the provider, with student and course (read by the paid-until view, which keeps the dues courses). */
    @Query("select e from com.kursbul.api.entity.student.CourseEnrolmentEntity e join fetch e.student s join fetch e.course c "
            + "where c.provider.id = :providerId and s.status = com.kursbul.api.entity.student.enums.StudentStatus.ACTIVE and e.startDate <= :today "
            + "and (e.endDate is null or e.endDate >= :today)")
    List<com.kursbul.api.entity.student.CourseEnrolmentEntity> openEnrolmentsOfProvider(@Param("providerId") UUID providerId, @Param("today") LocalDate today);

    /** The RECORDED records (not cancelled ones) of some students in one course, newest period first (the member side, doc 20). */
    @Query("select d from DuesPaymentEntity d join fetch d.student where d.course.id = :courseId and d.student.id in :studentIds "
            + "and d.status = com.kursbul.api.entity.dues.enums.DuesStatus.RECORDED order by d.periodStart desc, d.paidOn desc, d.id")
    List<DuesPaymentEntity> findRecordedOfStudents(@Param("courseId") UUID courseId, @Param("studentIds") Collection<UUID> studentIds);
}
