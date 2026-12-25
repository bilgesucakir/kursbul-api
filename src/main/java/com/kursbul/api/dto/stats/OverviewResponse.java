package com.kursbul.api.dto.stats;

import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The course overview table (doc 10 section 1). Two kinds of numbers, and the field comments say which is which:
 * <b>now</b> = the state at this moment, <b>period</b> = events inside the period.
 */
public record OverviewResponse(PeriodResponse period, List<CourseRow> courses, Totals totals) {

    /**
     * @param capacity          places of the course (null = not set)
     * @param acceptedViaApp    now: applications in status ACCEPTED (students who joined outside the app are not counted)
     * @param applications      period: applications submitted in the period
     * @param submitted         now: not looked at yet
     * @param inReview          now: in review
     * @param waitingForTryout  now: invited to the tryout; null unless the course is a sports course with tryouts
     * @param rejected          period: rejected in the period, with the reasons
     * @param leftOrRemoved     period: students who left or were removed in the period
     * @param pageViews         period: views of the public course page; null when the plan lacks STATS_FUNNEL (Başlangıç), also in the totals
     * @param saveCount         now: how many accounts have this course saved (a count only, never who; doc 22)
     * @param popularityRank    1 = most popular among the rows shown (most applications, then most page views when the plan has them); ties share a rank
     */
    public record CourseRow(UUID courseId, String name, CourseType type, LessonFormat lessonFormat, CourseStatus status, Integer capacity,
                            long acceptedViaApp, long applications, long submitted, long inReview, Long waitingForTryout,
                            Rejected rejected, long leftOrRemoved, Long pageViews, long saveCount, int popularityRank) {
    }

    /** {@code byReason} always has every {@code RejectionReason} plus {@code NONE} (no reason given). */
    public record Rejected(long total, Map<String, Long> byReason) {
    }

    /** Sums over the rows shown. {@code capacity} adds only the courses that have one. */
    public record Totals(Long capacity, long acceptedViaApp, long applications, long submitted, long inReview, long waitingForTryout,
                         long rejected, long leftOrRemoved, Long pageViews, long saveCount) {
    }
}
