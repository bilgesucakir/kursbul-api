package com.kursbul.api.util.notification;

import com.kursbul.api.util.StatsDays;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.stream.Collectors;

/**
 * The pure rules of the weekly {@code NEW_COURSE_MATCH} digest (doc 06, doc 20). A digest belongs to a week, named by its Monday (Turkish calendar),
 * and counts the courses first published in the seven days before that Monday 00:00 Europe/Istanbul. The window does not depend on the hour the job
 * runs, so a rerun on the same week counts the same courses.
 */
public final class CourseMatchRules {

    /** The value of {@code kind} in the payload of a weekly digest. */
    public static final String KIND_WEEKLY = "WEEKLY_DIGEST";

    private CourseMatchRules() {
    }

    /** The Monday of the week {@code day} is in. */
    public static LocalDate weekStart(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    /** Start of the counted window (inclusive): the Monday before {@code weekStart}, 00:00 Turkish time. */
    public static OffsetDateTime windowStart(LocalDate weekStart) {
        return StatsDays.startOf(weekStart.minusDays(7));
    }

    /** End of the counted window (exclusive): {@code weekStart} 00:00 Turkish time. */
    public static OffsetDateTime windowEnd(LocalDate weekStart) {
        return StatsDays.startOf(weekStart);
    }

    /** The branch ids as the search parameter wants them: sorted, comma separated ({@code 3,7}). */
    public static String branchIds(List<Integer> branchIds) {
        return branchIds.stream().sorted().distinct().map(String::valueOf).collect(Collectors.joining(","));
    }

    /**
     * The query string of the search the digest opens (doc 18 parameter names, the same the web puts in its address):
     * {@code branchIds=3,7} and, when the account has a location preference, {@code &districtId=12} and / or {@code &cityId=34}.
     */
    public static String searchQuery(List<Integer> branchIds, Integer districtId, Integer cityId) {
        StringBuilder q = new StringBuilder("branchIds=").append(branchIds(branchIds));
        if (districtId != null) {
            q.append("&districtId=").append(districtId);
        }
        if (cityId != null) {
            q.append("&cityId=").append(cityId);
        }
        return q.toString();
    }
}
