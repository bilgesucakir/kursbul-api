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
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link DuesPaymentEntity}. A record is always looked up together with its course and the provider of the path. */
public interface DuesPaymentRepository extends JpaRepository<DuesPaymentEntity, UUID> {

    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.id = :id and d.course.id = :courseId and d.course.provider.id = :providerId")
    Optional<DuesPaymentEntity> findOfCourse(@Param("id") UUID id, @Param("courseId") UUID courseId, @Param("providerId") UUID providerId);

    /** The records (any status) of a course with this billing period and a period start in [lo, hi], oldest first: the list of "a period". */
    @EntityGraph(attributePaths = {"student", "course", "recordedBy", "updatedBy", "cancelledBy"})
    @Query("select d from DuesPaymentEntity d where d.course.id = :courseId and d.billingPeriod = :billing and d.periodStart >= :lo and d.periodStart <= :hi "
            + "order by d.paidOn, d.createdAt, d.id")
    List<DuesPaymentEntity> findInRange(@Param("courseId") UUID courseId, @Param("billing") BillingPeriod billing, @Param("lo") LocalDate lo,
                                        @Param("hi") LocalDate hi);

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
}
