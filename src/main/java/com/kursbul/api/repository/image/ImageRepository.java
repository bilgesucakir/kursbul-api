package com.kursbul.api.repository.image;

import com.kursbul.api.entity.image.ImageEntity;
import com.kursbul.api.entity.image.enums.ImageKind;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data repository for {@link ImageEntity}. A child is always looked up together with its parent (and the provider of
 * the path), so another provider's picture is a 404, never a leak.
 */
public interface ImageRepository extends JpaRepository<ImageEntity, UUID> {

    /** The logo of a provider. */
    Optional<ImageEntity> findByProvider_IdAndKind(UUID providerId, ImageKind kind);

    List<ImageEntity> findByProvider_IdAndKindIn(UUID providerId, Collection<ImageKind> kinds);

    /** One photo of a course of the provider. */
    Optional<ImageEntity> findByIdAndCourse_IdAndCourse_Provider_Id(UUID id, UUID courseId, UUID providerId);

    /** One photo of a location of the provider. */
    Optional<ImageEntity> findByIdAndLocation_IdAndLocation_Provider_Id(UUID id, UUID locationId, UUID providerId);

    @Query("select i from ImageEntity i where i.course.id = :courseId and i.kind = com.kursbul.api.entity.image.enums.ImageKind.COURSE_PHOTO "
            + "order by i.position, i.createdAt, i.id")
    List<ImageEntity> findCoursePhotos(@Param("courseId") UUID courseId);

    @Query("select i from ImageEntity i where i.course.id in :courseIds and i.kind = com.kursbul.api.entity.image.enums.ImageKind.COURSE_PHOTO "
            + "order by i.position, i.createdAt, i.id")
    List<ImageEntity> findCoursePhotosOfCourses(@Param("courseIds") Collection<UUID> courseIds);

    @Query("select i from ImageEntity i where i.location.id in :locationIds and i.kind = com.kursbul.api.entity.image.enums.ImageKind.LOCATION_PHOTO "
            + "order by i.position, i.createdAt, i.id")
    List<ImageEntity> findLocationPhotos(@Param("locationIds") Collection<UUID> locationIds);

    @Query("select i from ImageEntity i where i.provider.id in :providerIds and i.kind = com.kursbul.api.entity.image.enums.ImageKind.PROVIDER_LOGO")
    List<ImageEntity> findLogosOfProviders(@Param("providerIds") Collection<UUID> providerIds);

    long countByCourse_Id(UUID courseId);

    long countByLocation_Id(UUID locationId);
}
