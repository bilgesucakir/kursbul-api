package com.kursbul.api.repository.dues;

import com.kursbul.api.entity.dues.DuesReminderSentEntity;
import com.kursbul.api.entity.dues.DuesReminderSentId;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data repository for {@link DuesReminderSentEntity} (the idempotency rows of the dues reminder job). */
public interface DuesReminderSentRepository extends JpaRepository<DuesReminderSentEntity, DuesReminderSentId> {

    /**
     * Claims a reminder: inserts the row, or does nothing when it exists. Returns 1 for the first claim (go ahead and send), 0 when it was claimed
     * before (a rerun, or another instance). {@code kind} is {@code FIRST} or {@code LAST}.
     */
    @Modifying
    @Query(value = """
            insert into dues_reminder_sent (enrolment_id, period_start, kind, sent_at)
            values (:enrolmentId, :periodStart, :kind, :sentAt)
            on conflict (enrolment_id, period_start, kind) do nothing
            """, nativeQuery = true)
    int claim(@Param("enrolmentId") UUID enrolmentId, @Param("periodStart") LocalDate periodStart, @Param("kind") String kind,
              @Param("sentAt") Instant sentAt);
}
