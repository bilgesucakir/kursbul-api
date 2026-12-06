package com.kursbul.api.service.search.support;

import com.kursbul.api.util.search.PublicVisibility;
import com.kursbul.api.util.search.PublicVenuePhotos;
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
    private final PublicVisibilitySql publicSql;

    public PublicVisibilityChecker(EntityManager em, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.em = em;
    }

    public boolean providerIsPublic(UUID providerId) {
        return count("select count(*) from provider p where p.id = :id and " + publicSql.providerActive(), providerId, null);
    }

    public boolean courseIsPublic(UUID courseId) {
        return count("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and " + publicSql.coursePublic(), courseId, null);
    }

    /**
     * Can the public see this picture? A logo or cover: the provider is active. A course photo: the course is public. A venue photo:
     * the venue shows its exact address and the provider is active (a photo of the building would reveal a hidden venue, doc 25).
     */
    public boolean imageIsPublic(UUID imageId) {
        return count("select count(*) from image i join provider p on p.id = i.provider_id left join course c on c.id = i.course_id "
                + "left join location l on l.id = i.location_id where i.id = :id and " + publicSql.providerActive() + " and ("
                + "i.kind in ('PROVIDER_LOGO', 'PROVIDER_COVER') or (i.kind = 'COURSE_PHOTO' and c.status = 'PUBLISHED') "
                + "or (i.kind = 'LOCATION_PHOTO' and " + PublicVenuePhotos.VISIBLE + "))", imageId, null);
    }

    /** The course is public and belongs to this provider. */
    public boolean courseIsPublicOf(UUID courseId, UUID providerId) {
        return count("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and p.id = :providerId and "
                + publicSql.coursePublic(), courseId, providerId);
    }

    private boolean count(String sql, UUID id, UUID providerId) {
        var q = em.createNativeQuery(sql).setParameter("id", id);
        if (providerId != null) {
            q.setParameter("providerId", providerId);
        }
        return ((Number) q.getSingleResult()).longValue() > 0;
    }
}
