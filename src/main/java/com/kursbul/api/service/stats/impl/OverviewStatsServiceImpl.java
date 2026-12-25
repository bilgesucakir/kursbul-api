package com.kursbul.api.service.stats.impl;

import static com.kursbul.api.util.stats.StatsSupport.reasons;

import com.kursbul.api.dto.stats.OverviewResponse;
import com.kursbul.api.dto.stats.OverviewResponse.CourseRow;
import com.kursbul.api.dto.stats.OverviewResponse.Rejected;
import com.kursbul.api.dto.stats.OverviewResponse.Totals;
import com.kursbul.api.dto.stats.PeriodResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.service.stats.OverviewStatsService;
import com.kursbul.api.service.stats.support.StatsCourses;
import com.kursbul.api.service.stats.support.StatsCourses.Course;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The course overview table of the dashboard (doc 10 section 1, doc 22). All numbers come from a handful of grouped queries, never one per course. */
@Service
public class OverviewStatsServiceImpl implements OverviewStatsService {

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsCourses courses;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public OverviewStatsServiceImpl(NamedParameterJdbcTemplate jdbc, StatsCourses courses, StatsEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    private record Counts(long applications, long submitted, long inReview, long tryout, long accepted, long leftRemoved) {
    }

    @Override
    @Transactional(readOnly = true)
    public OverviewResponse overview(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter) {
        entitlements.requireStats(providerId, StatsFeature.OVERVIEW);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        List<Course> list = courses.load(providerId, filter);
        if (list.isEmpty()) {
            return new OverviewResponse(PeriodResponse.of(period), List.of(), totals(List.of(), entitlements.showsViews(providerId)));
        }
        List<UUID> ids = StatsCourses.ids(list);
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids).addValue("from", period.startAt()).addValue("to", period.endAt())
                .addValue("fromDay", period.from()).addValue("toDay", period.to());

        Map<UUID, Counts> counts = new HashMap<>();
        jdbc.query("select a.course_id, "
                + "count(*) filter (where a.submitted_at >= :from and a.submitted_at < :to) as in_period, "
                + "count(*) filter (where a.status = 'SUBMITTED') as submitted, "
                + "count(*) filter (where a.status = 'IN_REVIEW') as in_review, "
                + "count(*) filter (where a.status = 'TRYOUT_PENDING') as tryout, "
                + "count(*) filter (where a.status = 'ACCEPTED') as accepted, "
                + "count(*) filter (where a.status in ('LEFT', 'REMOVED') and a.final_status_at >= :from and a.final_status_at < :to) as left_removed "
                + "from application a where a.course_id in (:ids) group by a.course_id", p, rs -> {
            counts.put(rs.getObject("course_id", UUID.class), new Counts(rs.getLong("in_period"), rs.getLong("submitted"), rs.getLong("in_review"),
                    rs.getLong("tryout"), rs.getLong("accepted"), rs.getLong("left_removed")));
        });
        Map<UUID, Map<String, Long>> rejected = new HashMap<>();
        jdbc.query("select a.course_id, coalesce(a.rejection_reason, 'NONE') as reason, count(*) as n from application a "
                + "where a.course_id in (:ids) and a.status = 'REJECTED' and a.final_status_at >= :from and a.final_status_at < :to "
                + "group by a.course_id, coalesce(a.rejection_reason, 'NONE')", p, rs -> {
            rejected.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> reasons()).put(rs.getString("reason"), rs.getLong("n"));
        });
        Map<UUID, Long> views = new HashMap<>();
        jdbc.query("select course_id, sum(page_views) as n from course_daily_counter where course_id in (:ids) and day >= :fromDay and day <= :toDay "
                + "group by course_id", p, rs -> {
            views.put(rs.getObject("course_id", UUID.class), rs.getLong("n"));
        });

        Map<UUID, Long> saves = new HashMap<>();
        jdbc.query("select course_id, count(*) as n from saved_course where course_id in (:ids) group by course_id", p, rs -> {
            saves.put(rs.getObject("course_id", UUID.class), rs.getLong("n"));
        });

        record Draft(Course course, Counts c, Map<String, Long> byReason, long views, long saves) {
        }
        List<Draft> drafts = new ArrayList<>();
        for (Course c : list) {
            drafts.add(new Draft(c, counts.getOrDefault(c.id(), new Counts(0, 0, 0, 0, 0, 0)), rejected.getOrDefault(c.id(), reasons()),
                    views.getOrDefault(c.id(), 0L), saves.getOrDefault(c.id(), 0L)));
        }
        List<CourseRow> rows = new ArrayList<>();
        // Page views belong to STATS_FUNNEL: without it they are not sent, and they do not decide the rank either.
        boolean showViews = entitlements.showsViews(providerId);
        // Most applications first, then most page views.
        Comparator<Draft> popularity = Comparator.comparingLong((Draft x) -> x.c().applications()).thenComparingLong(x -> showViews ? x.views() : 0).reversed();
        for (Draft d : drafts) {
            // Competition ranking: 1 + the number of courses that are strictly more popular.
            int rank = 1 + (int) drafts.stream().filter(o -> popularity.compare(o, d) < 0).count();
            long rejectedTotal = d.byReason().values().stream().mapToLong(Long::longValue).sum();
            rows.add(new CourseRow(d.course().id(), d.course().name(), d.course().type(), d.course().lessonFormat(), d.course().status(),
                    d.course().capacity(), d.c().accepted(), d.c().applications(), d.c().submitted(), d.c().inReview(),
                    d.course().sportsTryout() ? d.c().tryout() : null, new Rejected(rejectedTotal, d.byReason()), d.c().leftRemoved(),
                    showViews ? d.views() : null, d.saves(), rank));
        }
        return new OverviewResponse(PeriodResponse.of(period), rows, totals(rows, showViews));
    }

    private static Totals totals(List<CourseRow> rows, boolean showViews) {
        Long capacity = null;
        long accepted = 0, applications = 0, submitted = 0, inReview = 0, tryout = 0, rejected = 0, left = 0, views = 0, saves = 0;
        for (CourseRow r : rows) {
            if (r.capacity() != null) {
                capacity = (capacity == null ? 0 : capacity) + r.capacity();
            }
            accepted += r.acceptedViaApp();
            applications += r.applications();
            submitted += r.submitted();
            inReview += r.inReview();
            tryout += r.waitingForTryout() == null ? 0 : r.waitingForTryout();
            rejected += r.rejected().total();
            left += r.leftOrRemoved();
            views += r.pageViews() == null ? 0 : r.pageViews();
            saves += r.saveCount();
        }
        return new Totals(capacity, accepted, applications, submitted, inReview, tryout, rejected, left, showViews ? views : null, saves);
    }

}
