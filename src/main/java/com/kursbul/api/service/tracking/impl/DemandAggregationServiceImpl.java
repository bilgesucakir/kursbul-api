package com.kursbul.api.service.tracking.impl;

import com.kursbul.api.config.StatsProperties;
import com.kursbul.api.service.tracking.DemandAggregationService;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.LocalDate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rolls the raw {@code search_log} up into {@code demand_daily} and deletes old raw rows (doc 12 section 13, doc 22).
 * <p><b>Idempotent:</b> a day is rebuilt, not added to: its demand_daily rows are deleted and written again from the raw
 * rows, in one transaction. Running a day twice gives the same numbers. A day with no raw rows left (deleted by the
 * retention rule) is not touched, so a late run can never wipe a finished day.
 * <p>One search with several branch ids counts once for each branch; one without a branch counts once with branch null.
 * A search without a known city cannot be placed and is left out (demand_daily.city_id is required).
 */
@Service
public class DemandAggregationServiceImpl implements DemandAggregationService {

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsProperties props;
    private final Clock clock;

    public DemandAggregationServiceImpl(NamedParameterJdbcTemplate jdbc, StatsProperties props, Clock clock) {
        this.jdbc = jdbc;
        this.props = props;
        this.clock = clock;
    }

    /** The age bands of demand_daily (same cut-offs as {@code AgeBands} in the stats package). */
    private static final String AGE_BAND = "case when s.age is null then 'ANY' when s.age < 6 then 'UNDER_6' when s.age < 10 then 'AGE_6_9' "
            + "when s.age < 13 then 'AGE_10_12' when s.age < 16 then 'AGE_13_15' when s.age < 18 then 'AGE_16_17' else 'AGE_18_PLUS' end";

    /**
     * Rebuilds demand_daily for one local day (Europe/Istanbul).
     *
     * @return the number of demand_daily rows written (0 when the day has no raw rows)
     */
    @Override
    @Transactional
    public int aggregateDay(LocalDate day) {
        MapSqlParameterSource p = new MapSqlParameterSource().addValue("day", day)
                .addValue("from", StatsDays.startOf(day)).addValue("to", StatsDays.startOf(day.plusDays(1)));
        Integer raw = jdbc.queryForObject("select count(*) from search_log where occurred_at >= :from and occurred_at < :to", p, Integer.class);
        if (raw == null || raw == 0) {
            return 0;
        }
        jdbc.update("delete from demand_daily where day = :day", p);
        return jdbc.update("insert into demand_daily (day, city_id, district_id, branch_id, age_band, gender, used_disability_filter, "
                + "search_count, zero_result_count, avg_result_count) "
                + "select cast(:day as date), city_id, district_id, branch_id, age_band, gender, disability, count(*), "
                + "count(*) filter (where result_count = 0), least(round(cast(avg(result_count) as numeric), 2), 9999.99) from ("
                + "select s.city_id, s.district_id, b.branch_id, " + AGE_BAND + " as age_band, coalesce(s.gender, 'ALL') as gender, "
                + "coalesce(cast(s.filters ->> 'disabilityFilter' as boolean), false) as disability, coalesce(s.result_count, 0) as result_count "
                + "from search_log s left join lateral unnest(s.branch_ids) as b(branch_id) on true "
                + "where s.city_id is not null and s.occurred_at >= :from and s.occurred_at < :to) x "
                + "group by city_id, district_id, branch_id, age_band, gender, disability", p);
    }

    /** Deletes the raw rows older than the retention (default 30 days). Returns how many were deleted. */
    @Override
    @Transactional
    public int deleteOldSearchLog() {
        var cutoff = clock.instant().minus(java.time.Duration.ofDays(props.searchLogRetentionDays()));
        return jdbc.update("delete from search_log where occurred_at < :cutoff",
                new MapSqlParameterSource("cutoff", java.time.OffsetDateTime.ofInstant(cutoff, java.time.ZoneOffset.UTC)));
    }

    /** The nightly run: the last finished days (today is still open), then the retention delete. */
    @Override
    public void runNightly() {
        LocalDate today = StatsDays.today(clock);
        for (int back = props.catchUpDays(); back >= 1; back--) {
            aggregateDay(today.minusDays(back));
        }
        deleteOldSearchLog();
    }
}
