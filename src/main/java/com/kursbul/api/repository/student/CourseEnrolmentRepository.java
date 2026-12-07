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

    /** The open enrolments of a page of students, with their courses (no N+1 in the list). */
    @Query("select e from CourseEnrolmentEntity e join fetch e.course where e.student.id in :studentIds and e.endDate is null order by e.startDate, e.id")
    List<CourseEnrolmentEntity> findOpenOf(@Param("studentIds") Collection<UUID> studentIds);
}
