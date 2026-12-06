package com.kursbul.api.repository.image;

import com.kursbul.api.entity.image.ImageDeletionEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** The queue of image files that still have to be deleted from the storage (doc 25). */
public interface ImageDeletionRepository extends JpaRepository<ImageDeletionEntity, Long> {

    /** The oldest queued prefixes first. */
    List<ImageDeletionEntity> findTop100ByOrderByIdAsc();
}
