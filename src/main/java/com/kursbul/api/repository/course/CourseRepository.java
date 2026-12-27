package com.kursbul.api.repository.course;

import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LocationMode;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link CourseEntity}. */
public interface CourseRepository extends JpaRepository<CourseEntity, UUID>, JpaSpecificationExecutor<CourseEntity> {

    /** A course is always looked up together with the provider of the path, so another provider's course is a 404. */
    Optional<CourseEntity> findByIdAndProvider_Id(UUID id, UUID providerId);

    /** The course with a row lock: serialises photo uploads and re-ordering, so the limit of 8 cannot be passed by two requests at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CourseEntity c where c.id = :id and c.provider.id = :providerId")
    Optional<CourseEntity> findOfProviderForUpdate(@Param("id") UUID id, @Param("providerId") UUID providerId);

    /** Does a course that is not in this status use the location? (Location deletion: archived courses do not count.) */
    /** How many courses of the provider have this status (the plan limit MAX_COURSES counts PUBLISHED). */
    long countByProvider_IdAndStatus(UUID providerId, CourseStatus status);

    boolean existsByLocation_IdAndStatusNot(UUID locationId, CourseStatus status);

    /** Detaches archived courses from a location that is being deleted: they become "to be agreed". */
    @Modifying(flushAutomatically = true)
    @Query("update versioned CourseEntity c set c.location = null, c.locationMode = :mode where c.location.id = :locationId")
    int detachLocation(@Param("locationId") UUID locationId, @Param("mode") LocationMode mode);

    /**
     * Sets or clears the dues reminder days without touching the version of the course (the web may hold a course edit open while the reminder is
     * changed on the dues page). Both null clears.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CourseEntity c set c.duesReminderStartDay = :startDay, c.duesReminderEndDay = :endDay where c.id = :id")
    int setDuesReminder(@Param("id") UUID id, @Param("startDay") Short startDay, @Param("endDay") Short endDay);

    /** Sets or clears the payment dates of a ONE_TIME course, leaving the version of the course alone (as {@link #setDuesReminder}). Both null clears. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update CourseEntity c set c.duesWindowStart = :start, c.duesWindowEnd = :end where c.id = :id")
    int setDuesWindow(@Param("id") UUID id, @Param("start") LocalDate start, @Param("end") LocalDate end);

    /**
     * The courses the daily dues reminder job looks at (doc 33 section 17): reminder days set, MONTHLY, not free, not archived, of an active provider.
     * With the provider (its name goes into the text). Page by id.
     */
    @Query("select c from CourseEntity c join fetch c.provider p where c.duesReminderStartDay is not null "
            + "and c.billingPeriod = com.kursbul.api.entity.course.enums.BillingPeriod.MONTHLY and (c.free is null or c.free = false) "
            + "and c.priceAmount is not null and c.status <> com.kursbul.api.entity.course.enums.CourseStatus.ARCHIVED and p.active = true order by c.id")
    Slice<CourseEntity> findForDuesReminder(Pageable pageable);
}
