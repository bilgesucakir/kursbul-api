package com.kursbul.api.service.coursespace;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * "x people read this" (doc 20): the read marks of announcements and events and their counts.
 * <p>A mark is one row per (item, account) in {@code announcement_read} / {@code event_read}; marking twice keeps the first
 * time ({@code on conflict do nothing}). The caller has already checked that the account is an accepted member and that
 * the item belongs to the course. The provider side gets only counts, never the accounts: no query here returns an
 * account id. The table and column names in the SQL are the fixed ones of {@link Kind}, never client text.
 */
public interface CourseSpaceReadService {

    /**
     * Counts of one list or one item. {@code audience} is the number of accounts with an ACCEPTED application to the course
     * now; a read count only counts accounts that are in that audience now, so it is never larger than it.
     */
    record Counts(Map<UUID, Integer> read, int audience) {
        public int readOf(UUID itemId) {
            return read.getOrDefault(itemId, 0);
        }
    }

    void markAnnouncement(UUID announcementId, UUID accountId);

    void markEvent(UUID eventId, UUID accountId);

    /** Counts for announcements: two queries however many items (one grouped read count, one audience count). */
    Counts announcementCounts(UUID courseId, Collection<UUID> announcementIds);

    Counts eventCounts(UUID courseId, Collection<UUID> eventIds);
}
