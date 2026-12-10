package com.kursbul.api.service.stats.impl;

import com.kursbul.api.dto.stats.ApplicationStatsResponse;
import com.kursbul.api.dto.stats.ApplicationStatsResponse.CourseRow;
import com.kursbul.api.dto.stats.ApplicationStatsResponse.ResponseTime;
import com.kursbul.api.dto.stats.ApplicationStatsResponse.RetentionMonth;
import com.kursbul.api.dto.stats.ApplicationStatsResponse.Summary;
import com.kursbul.api.dto.stats.ApplicationStatsResponse.Tryout;
import com.kursbul.api.dto.stats.PeriodResponse;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.service.stats.ApplicationStatsService;
import com.kursbul.api.service.stats.WhoAppliesStatsService;
import com.kursbul.api.service.stats.support.StatsCourses;
import com.kursbul.api.service.stats.support.StatsCourses.Course;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.stats.StatsSupport;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applications and students (doc 10 section 1, doc 22): statuses, acceptance rate, rejection reasons, response time,
 * tryouts (sports), retention and active students. Counts of applications are operational numbers of the provider's own
 * inbox (it sees every one of these applications), so the minimum group size does not apply here; it applies to the
 * demographic breakdown in {@link WhoAppliesStatsService} and to the platform-wide demand data.
 */
@Service
public class ApplicationStatsServiceImpl implements ApplicationStatsService {

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsCourses courses;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public ApplicationStatsServiceImpl(NamedParameterJdbcTemplate jdbc, StatsCourses courses, StatsEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ApplicationStatsResponse applications(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter) {
        entitlements.requireStats(providerId, StatsFeature.APPLICATIONS);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        List<Course> list = courses.load(providerId, filter);
        List<RetentionMonth> emptyMonths = months(period, Map.of());
        if (list.isEmpty()) {
            return new ApplicationStatsResponse(PeriodResponse.of(period), summary(new Cohort()), List.of(),
                    new ResponseTime(0, 0, null, 0, 0, null), null, emptyMonths);
        }
        List<UUID> ids = StatsCourses.ids(list);
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids).addValue("from", period.startAt()).addValue("to", period.endAt())
                .addValue("provider", providerId);

        Map<UUID, Cohort> cohorts = new HashMap<>();
        jdbc.query("select course_id, status, count(*) as n, count(*) filter (where accepted_at is not null) as ever_accepted from application "
                + "where course_id in (:ids) and submitted_at >= :from and submitted_at < :to group by course_id, status", p, rs -> {
            Cohort c = cohorts.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new Cohort());
            c.byStatus.put(rs.getString("status"), rs.getLong("n"));
            c.acceptedEver += rs.getLong("ever_accepted");
        });
        jdbc.query("select course_id, coalesce(rejection_reason, 'NONE') as reason, count(*) as n from application "
                + "where course_id in (:ids) and status = 'REJECTED' and submitted_at >= :from and submitted_at < :to "
                + "group by course_id, coalesce(rejection_reason, 'NONE')", p, rs -> {
            cohorts.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new Cohort()).reasons.put(rs.getString("reason"), rs.getLong("n"));
        });
        Map<UUID, long[]> ended = new HashMap<>(); // {left, removed} by the day the student left
        jdbc.query("select course_id, status, count(*) as n from application where course_id in (:ids) and status in ('LEFT', 'REMOVED') "
                + "and final_status_at >= :from and final_status_at < :to group by course_id, status", p, rs -> {
            long[] e = ended.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new long[2]);
            e["LEFT".equals(rs.getString("status")) ? 0 : 1] = rs.getLong("n");
        });
        Map<UUID, Long> active = new HashMap<>();
        jdbc.query("select course_id, count(*) as n from application where course_id in (:ids) and status = 'ACCEPTED' group by course_id", p, rs -> {
            active.put(rs.getObject("course_id", UUID.class), rs.getLong("n"));
        });

        Cohort all = new Cohort();
        List<CourseRow> rows = new ArrayList<>();
        for (Course c : list) {
            Cohort k = cohorts.getOrDefault(c.id(), new Cohort());
            all.add(k);
            long[] e = ended.getOrDefault(c.id(), new long[2]);
            rows.add(new CourseRow(c.id(), c.name(), c.type(), c.capacity(), active.getOrDefault(c.id(), 0L), e[0], e[1], summary(k)));
        }
        return new ApplicationStatsResponse(PeriodResponse.of(period), summary(all), rows, responseTime(providerId, ids, p),
                tryout(list, p), retention(ids, period, p));
    }

    // ---------------------------------------------------------------- the cohort

    private static final class Cohort {
        final Map<String, Long> byStatus = new HashMap<>();
        final Map<String, Long> reasons = new HashMap<>();
        long acceptedEver;

        void add(Cohort o) {
            o.byStatus.forEach((k, v) -> byStatus.merge(k, v, Long::sum));
            o.reasons.forEach((k, v) -> reasons.merge(k, v, Long::sum));
            acceptedEver += o.acceptedEver;
        }
    }

    private static Summary summary(Cohort c) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (ApplicationStatus s : ApplicationStatus.values()) {
            long n = c.byStatus.getOrDefault(s.name(), 0L);
            byStatus.put(s.name(), n);
            total += n;
        }
        Map<String, Long> reasons = StatsSupport.reasons();
        reasons.replaceAll((k, v) -> c.reasons.getOrDefault(k, 0L));
        long rejected = byStatus.get(ApplicationStatus.REJECTED.name());
        BigDecimal rate = StatsSupport.rate(c.acceptedEver, c.acceptedEver + rejected);
        return new Summary(total, byStatus, c.acceptedEver, rejected, rate, reasons);
    }

    // ---------------------------------------------------------------- response time

    private ResponseTime responseTime(UUID providerId, List<UUID> ids, MapSqlParameterSource p) {
        long[] first = new long[2];
        BigDecimal[] avg = new BigDecimal[1];
        jdbc.query("select count(*) filter (where first_response_at is not null) as answered, "
                + "count(*) filter (where status = 'SUBMITTED') as waiting, "
                + "avg(extract(epoch from (first_response_at - submitted_at))) filter (where first_response_at is not null) as secs "
                + "from application where course_id in (:ids) and submitted_at >= :from and submitted_at < :to", p, rs -> {
            first[0] = rs.getLong("answered");
            first[1] = rs.getLong("waiting");
            avg[0] = hours(rs.getBigDecimal("secs"));
        });
        long[] chat = new long[2];
        BigDecimal[] chatAvg = new BigDecimal[1];
        // First user message of each conversation of the provider, and the first provider message after it.
        jdbc.query("select count(*) as n, count(r.reply_at) as replied, avg(extract(epoch from (r.reply_at - f.first_at))) as secs "
                + "from conversation c "
                + "join lateral (select min(m.created_at) as first_at from message m where m.conversation_id = c.id and m.kind = 'TEXT' and m.sender_side = 'USER') f on f.first_at is not null "
                + "left join lateral (select min(m.created_at) as reply_at from message m where m.conversation_id = c.id and m.kind = 'TEXT' and m.sender_side = 'PROVIDER' "
                + "and m.created_at > f.first_at) r on true "
                + "where c.provider_id = :provider and f.first_at >= :from and f.first_at < :to", p, rs -> {
            chat[0] = rs.getLong("n");
            chat[1] = rs.getLong("replied");
            chatAvg[0] = hours(rs.getBigDecimal("secs"));
        });
        return new ResponseTime(first[0], first[1], avg[0], chat[0], chat[1], chatAvg[0]);
    }

    private static BigDecimal hours(BigDecimal seconds) {
        return seconds == null ? null : seconds.divide(BigDecimal.valueOf(3600), 1, RoundingMode.HALF_UP);
    }

    // ---------------------------------------------------------------- tryouts (sports only)

    private Tryout tryout(List<Course> list, MapSqlParameterSource p) {
        List<UUID> tryoutCourses = list.stream().filter(Course::sportsTryout).map(Course::id).toList();
        if (tryoutCourses.isEmpty()) {
            return null;
        }
        MapSqlParameterSource q = new MapSqlParameterSource("ids", tryoutCourses).addValue("from", p.getValue("from")).addValue("to", p.getValue("to"));
        long[] n = new long[5];
        jdbc.query("select count(*) filter (where tryout_at is not null) as invited, "
                + "count(*) filter (where status = 'TRYOUT_PENDING') as waiting, "
                + "count(*) filter (where status = 'REJECTED' and rejection_reason = 'DID_NOT_ATTEND_TRYOUT') as no_show, "
                + "count(*) filter (where tryout_at is not null and accepted_at is not null) as accepted, "
                + "count(*) filter (where status = 'REJECTED' and rejection_reason = 'TRYOUT_RESULT') as failed "
                + "from application where course_id in (:ids) and submitted_at >= :from and submitted_at < :to", q, rs -> {
            n[0] = rs.getLong("invited");
            n[1] = rs.getLong("waiting");
            n[2] = rs.getLong("no_show");
            n[3] = rs.getLong("accepted");
            n[4] = rs.getLong("failed");
        });
        return new Tryout(n[0], n[1], n[2], n[3], n[4]);
    }

    // ---------------------------------------------------------------- retention per month

    private List<RetentionMonth> retention(List<UUID> ids, StatsPeriod period, MapSqlParameterSource p) {
        Map<String, long[]> byMonth = new HashMap<>();
        jdbc.query("select to_char(final_status_at at time zone 'Europe/Istanbul', 'YYYY-MM') as m, status, count(*) as n from application "
                + "where course_id in (:ids) and status in ('LEFT', 'REMOVED') and final_status_at >= :from and final_status_at < :to "
                + "group by 1, status", p, rs -> {
            long[] e = byMonth.computeIfAbsent(rs.getString("m"), k -> new long[2]);
            e["LEFT".equals(rs.getString("status")) ? 0 : 1] = rs.getLong("n");
        });
        return months(period, byMonth);
    }

    /** Every month the period touches, in order, zero filled. */
    private static List<RetentionMonth> months(StatsPeriod period, Map<String, long[]> byMonth) {
        List<RetentionMonth> out = new ArrayList<>();
        for (YearMonth m = YearMonth.from(period.from()); !m.isAfter(YearMonth.from(period.to())); m = m.plusMonths(1)) {
            long[] e = byMonth.getOrDefault(m.toString(), new long[2]);
            out.add(new RetentionMonth(m.toString(), e[0], e[1]));
        }
        return out;
    }
}
