package com.kursbul.api.service.stats.impl;

import static com.kursbul.api.util.stats.StatsSupport.rate;

import com.kursbul.api.dto.stats.FunnelResponse;
import com.kursbul.api.dto.stats.FunnelResponse.CourseFunnel;
import com.kursbul.api.dto.stats.FunnelResponse.Numbers;
import com.kursbul.api.dto.stats.FunnelResponse.Rates;
import com.kursbul.api.dto.stats.FunnelResponse.SeriesPoint;
import com.kursbul.api.dto.stats.PeriodResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.service.stats.FunnelStatsService;
import com.kursbul.api.service.stats.support.StatsCourses;
import com.kursbul.api.service.stats.support.StatsCourses.Course;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The visibility funnel: impressions, page views, contact taps, apply starts, applications, with rates and the previous period (doc 10, doc 22). */
@Service
public class FunnelStatsServiceImpl implements FunnelStatsService {

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsCourses courses;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public FunnelStatsServiceImpl(NamedParameterJdbcTemplate jdbc, StatsCourses courses, StatsEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    /** Raw counts of one course (or of everything) in one period. */
    private record Raw(long impressions, long pageViews, long contactTaps, long applyStarts, long applications) {

        static final Raw ZERO = new Raw(0, 0, 0, 0, 0);

        Raw plus(Raw o) {
            return new Raw(impressions + o.impressions, pageViews + o.pageViews, contactTaps + o.contactTaps, applyStarts + o.applyStarts,
                    applications + o.applications);
        }

        Numbers numbers() {
            return new Numbers(impressions, pageViews, contactTaps, applyStarts, applications,
                    new Rates(rate(pageViews, impressions), rate(contactTaps, pageViews), rate(applyStarts, pageViews),
                            rate(applications, pageViews), rate(applications, applyStarts)));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public FunnelResponse funnel(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter, Granularity granularity) {
        entitlements.requireStats(providerId, StatsFeature.FUNNEL);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        StatsPeriod previous = period.previous();
        Granularity g = granularity == null ? Granularity.WEEK : granularity;
        List<Course> list = courses.load(providerId, filter);
        PeriodResponse cur = PeriodResponse.of(period);
        PeriodResponse prev = PeriodResponse.of(previous);
        if (list.isEmpty()) {
            return new FunnelResponse(cur, prev, g.name(), Raw.ZERO.numbers(), Raw.ZERO.numbers(), List.of(), List.of());
        }
        List<UUID> ids = StatsCourses.ids(list);
        Map<UUID, Raw> now = raw(ids, period);
        Map<UUID, Raw> before = raw(ids, previous);

        Raw totalNow = Raw.ZERO;
        Raw totalBefore = Raw.ZERO;
        List<CourseFunnel> rows = new ArrayList<>();
        for (Course c : list) {
            Raw a = now.getOrDefault(c.id(), Raw.ZERO);
            Raw b = before.getOrDefault(c.id(), Raw.ZERO);
            totalNow = totalNow.plus(a);
            totalBefore = totalBefore.plus(b);
            rows.add(new CourseFunnel(c.id(), c.name(), a.numbers(), b.numbers()));
        }
        return new FunnelResponse(cur, prev, g.name(), totalNow.numbers(), totalBefore.numbers(), rows, series(ids, period, g));
    }

    private Map<UUID, Raw> raw(List<UUID> ids, StatsPeriod period) {
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids).addValue("fromDay", period.from()).addValue("toDay", period.to())
                .addValue("from", period.startAt()).addValue("to", period.endAt());
        Map<UUID, long[]> sums = new HashMap<>();
        jdbc.query("select course_id, sum(impressions) as i, sum(page_views) as v, sum(contact_taps) as t, sum(apply_starts) as s "
                + "from course_daily_counter where course_id in (:ids) and day >= :fromDay and day <= :toDay group by course_id", p, rs -> {
            sums.put(rs.getObject("course_id", UUID.class), new long[] {rs.getLong("i"), rs.getLong("v"), rs.getLong("t"), rs.getLong("s"), 0});
        });
        jdbc.query("select course_id, count(*) as n from application where course_id in (:ids) and submitted_at >= :from and submitted_at < :to "
                + "group by course_id", p, rs -> {
            sums.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new long[5])[4] = rs.getLong("n");
        });
        Map<UUID, Raw> out = new HashMap<>();
        sums.forEach((id, s) -> out.put(id, new Raw(s[0], s[1], s[2], s[3], s[4])));
        return out;
    }

    private List<SeriesPoint> series(List<UUID> ids, StatsPeriod period, Granularity g) {
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids).addValue("fromDay", period.from()).addValue("toDay", period.to())
                .addValue("from", period.startAt()).addValue("to", period.endAt()).addValue("unit", g.sql);
        Map<LocalDate, long[]> buckets = new TreeMap<>();
        jdbc.query("select cast(date_trunc(:unit, cast(day as timestamp)) as date) as b, sum(impressions) as i, sum(page_views) as v, "
                + "sum(contact_taps) as t, sum(apply_starts) as s from course_daily_counter where course_id in (:ids) and day >= :fromDay and day <= :toDay "
                + "group by 1", p, rs -> {
            buckets.put(rs.getObject("b", LocalDate.class), new long[] {rs.getLong("i"), rs.getLong("v"), rs.getLong("t"), rs.getLong("s"), 0});
        });
        jdbc.query("select cast(date_trunc(:unit, a.submitted_at at time zone 'Europe/Istanbul') as date) as b, count(*) as n from application a "
                + "where a.course_id in (:ids) and a.submitted_at >= :from and a.submitted_at < :to group by 1", p, rs -> {
            buckets.computeIfAbsent(rs.getObject("b", LocalDate.class), k -> new long[5])[4] = rs.getLong("n");
        });
        List<SeriesPoint> out = new ArrayList<>();
        buckets.forEach((day, s) -> out.add(new SeriesPoint(day, new Raw(s[0], s[1], s[2], s[3], s[4]).numbers())));
        return out;
    }

}
