package com.kursbul.api.repository.notification;

import com.kursbul.api.entity.notification.CourseMatchDigestSentEntity;
import com.kursbul.api.entity.notification.CourseMatchDigestSentId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link CourseMatchDigestSentEntity} (the idempotency rows of the weekly course match digest). */
public interface CourseMatchDigestSentRepository extends JpaRepository<CourseMatchDigestSentEntity, CourseMatchDigestSentId> {

    /**
     * Claims the digest of an account for a week: inserts the row, or does nothing when it exists. Returns 1 for the first claim (go ahead and send),
     * 0 when it was claimed before (a rerun, or another instance).
     */
    @Modifying
    @Query(value = """
            insert into course_match_digest_sent (account_id, week_start, course_count, sent_at)
            values (:accountId, :weekStart, :courseCount, :sentAt)
            on conflict (account_id, week_start) do nothing
            """, nativeQuery = true)
    int claim(@Param("accountId") UUID accountId, @Param("weekStart") LocalDate weekStart, @Param("courseCount") int courseCount,
              @Param("sentAt") Instant sentAt);
}
