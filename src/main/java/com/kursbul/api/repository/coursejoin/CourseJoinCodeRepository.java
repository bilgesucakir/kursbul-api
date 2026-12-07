package com.kursbul.api.repository.coursejoin;

import com.kursbul.api.entity.coursejoin.CourseJoinCodeEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data repository for {@link CourseJoinCodeEntity}. */
public interface CourseJoinCodeRepository extends JpaRepository<CourseJoinCodeEntity, UUID> {

    Optional<CourseJoinCodeEntity> findByCourse_Id(UUID courseId);

    /** The lookup by the (normalised) code: the course and its provider come with it. */
    @EntityGraph(attributePaths = {"course", "course.provider"})
    Optional<CourseJoinCodeEntity> findByCode(String code);

    boolean existsByCode(String code);
}
