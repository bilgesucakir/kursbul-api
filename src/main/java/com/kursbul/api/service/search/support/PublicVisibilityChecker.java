package com.kursbul.api.service.search.support;

import com.kursbul.api.util.search.PublicVisibility;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * "Is this provider / course public?" for the features that take an id from a client (chat, reports). It runs the
 * fragments of {@link PublicVisibility}, so it can never disagree with search. A caller turns {@code false} into the same
 * 404 as for an id that does not exist.
 */
@Component
public class PublicVisibilityChecker {

    private final EntityManager em;

    public PublicVisibilityChecker(EntityManager em) {
        this.em = em;
    }

    public boolean providerIsPublic(UUID providerId) {
        return count("select count(*) from provider p where p.id = :id and " + PublicVisibility.PROVIDER_ACTIVE, providerId, null);
    }

    public boolean courseIsPublic(UUID courseId) {
        return count("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and " + PublicVisibility.COURSE_PUBLIC, courseId, null);
    }

    /** The course is public and belongs to this provider. */
    public boolean courseIsPublicOf(UUID courseId, UUID providerId) {
        return count("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and p.id = :providerId and "
                + PublicVisibility.COURSE_PUBLIC, courseId, providerId);
    }

    private boolean count(String sql, UUID id, UUID providerId) {
        var q = em.createNativeQuery(sql).setParameter("id", id);
        if (providerId != null) {
            q.setParameter("providerId", providerId);
        }
        return ((Number) q.getSingleResult()).longValue() > 0;
    }
}
