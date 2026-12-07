package com.kursbul.api.service.coursejoin;

import java.time.Instant;

/** The clean-up of course joins (doc 31): unanswered joins expire, old ended ones are deleted. Called by the nightly job; tests call it with a "now" of their own. */
public interface CourseJoinExpiryService {

    /**
     * PENDING joins older than {@code kursbul.course-joins.pending-ttl} become EXPIRED (in-app notice to the user, activity entry by the system),
     * at most one batch.
     *
     * @return how many were expired (a full batch means there may be more)
     */
    int expireDue(Instant now);

    /** Deletes REJECTED, WITHDRAWN and EXPIRED joins two years after their last change (like ended applications, doc 07). ACCEPTED ones stay as history until the account goes. */
    int deleteOldEnded(Instant now);
}
