package com.kursbul.api.service.coursespace.impl;

import com.kursbul.api.service.coursespace.CourseSpaceReadService;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * "x people read this" (doc 20): the read marks of announcements and events and their counts.
 * <p>A mark is one row per (item, account) in {@code announcement_read} / {@code event_read}; marking twice keeps the first
 * time ({@code on conflict do nothing}). The caller has already checked that the account is an accepted member and that
 * the item belongs to the course. The provider side gets only counts, never the accounts: no query here returns an
 * account id. The table and column names in the SQL are the fixed ones of {@link Kind}, never client text.
 */
@Service
public class CourseSpaceReadServiceImpl implements CourseSpaceReadService {

    /** The two kinds of item and where their marks live. */
    enum Kind {
        ANNOUNCEMENT("announcement_read", "announcement_id"),
        EVENT("event_read", "event_id");

        private final String table;
        private final String column;

        Kind(String table, String column) {
            this.table = table;
            this.column = column;
        }
    }

    /** The members of a course (doc 20, doc 31): accepted applicants and accounts linked to a student with an open enrolment, each once. */
    private static final String MEMBERS = "select account_id from application where course_id = :course and status = 'ACCEPTED' "
            + "union select s.linked_account_id from course_enrolment e join student s on s.id = e.student_id "
            + "where e.course_id = :course and e.end_date is null and s.linked_account_id is not null";

    private final NamedParameterJdbcTemplate jdbc;
    private final Clock clock;

    public CourseSpaceReadServiceImpl(NamedParameterJdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public void markAnnouncement(UUID announcementId, UUID accountId) {
        mark(Kind.ANNOUNCEMENT, announcementId, accountId);
    }

    @Override
    public void markEvent(UUID eventId, UUID accountId) {
        mark(Kind.EVENT, eventId, accountId);
    }

    private void mark(Kind kind, UUID itemId, UUID accountId) {
        jdbc.update("insert into " + kind.table + " (" + kind.column + ", account_id, read_at) values (:item, :account, :at) "
                        + "on conflict (" + kind.column + ", account_id) do nothing",
                new MapSqlParameterSource("item", itemId).addValue("account", accountId)
                        .addValue("at", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC)));
    }

    /** Counts for announcements: two queries however many items (one grouped read count, one audience count). */
    @Override
    public Counts announcementCounts(UUID courseId, Collection<UUID> announcementIds) {
        return counts(Kind.ANNOUNCEMENT, courseId, announcementIds);
    }

    @Override
    public Counts eventCounts(UUID courseId, Collection<UUID> eventIds) {
        return counts(Kind.EVENT, courseId, eventIds);
    }

    private Counts counts(Kind kind, UUID courseId, Collection<UUID> itemIds) {
        MapSqlParameterSource p = new MapSqlParameterSource("course", courseId);
        Integer audience = jdbc.queryForObject(
                "select count(*) from (" + MEMBERS + ") m", p, Integer.class);
        Map<UUID, Integer> read = new HashMap<>();
        if (!itemIds.isEmpty()) {
            p.addValue("ids", List.copyOf(itemIds));
            jdbc.query("select r." + kind.column + " as item, count(*) as n from " + kind.table + " r "
                    + "where r." + kind.column + " in (:ids) and exists (select 1 from (" + MEMBERS + ") m "
                    + "where m.account_id = r.account_id) group by r." + kind.column, p, rs -> {
                read.put(rs.getObject("item", UUID.class), rs.getInt("n"));
            });
        }
        return new Counts(read, audience == null ? 0 : audience);
    }
}
