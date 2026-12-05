package com.kursbul.api.dto.stats;

import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Applications and students (doc 10 section 1). The <b>cohort</b> is the applications submitted in the period; the status
 * numbers are the current status of that cohort. Left / removed and the monthly retention count by the day the student
 * left, whenever the application was submitted.
 */
public record ApplicationStatsResponse(PeriodResponse period, Summary total, List<CourseRow> courses, ResponseTime responseTime,
                                       Tryout tryout, List<RetentionMonth> retention) {

    /**
     * @param applications     the cohort size
     * @param byStatus         every {@code ApplicationStatus} with its count (zero filled)
     * @param acceptedEver     cohort applications that were accepted at some time (still ACCEPTED, or later LEFT / REMOVED)
     * @param rejected         cohort applications now REJECTED
     * @param acceptanceRate   acceptedEver / (acceptedEver + rejected), 4 decimals; null when there is no decision yet
     * @param rejectionReasons the reasons of the rejected ones (every reason plus {@code NONE})
     */
    public record Summary(long applications, Map<String, Long> byStatus, long acceptedEver, long rejected, BigDecimal acceptanceRate,
                          Map<String, Long> rejectionReasons) {
    }

    /**
     * @param activeStudents now: applications in status ACCEPTED
     * @param left           period: students who left in the period
     * @param removed        period: students removed in the period
     */
    public record CourseRow(UUID courseId, String name, CourseType type, Integer capacity, long activeStudents, long left, long removed,
                            Summary summary) {
    }

    /**
     * Response time: first status change after the application was submitted. {@code averageHours} is over the answered
     * applications. The chat figures cover the whole provider (a conversation belongs to a provider, not to a course):
     * conversations whose first user message fell in the period, how many got a provider reply, and the average time to
     * the first reply.
     */
    public record ResponseTime(long answered, long awaitingFirstResponse, BigDecimal averageHours, long chatConversations, long chatReplied,
                               BigDecimal chatAverageFirstReplyHours) {
    }

    /** Sports courses with tryouts only; the whole object is null when there are none. */
    public record Tryout(long invited, long waitingNow, long didNotAttend, long acceptedAfterTryout, long rejectedAfterTryout) {
    }

    /** {@code month} is "YYYY-MM". Every month of the period is listed. */
    public record RetentionMonth(String month, long left, long removed) {
    }
}
