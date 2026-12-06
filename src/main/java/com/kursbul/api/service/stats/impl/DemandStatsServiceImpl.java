package com.kursbul.api.service.stats.impl;

import com.kursbul.api.dto.stats.DemandResponse;
import com.kursbul.api.dto.stats.DemandResponse.Accessibility;
import com.kursbul.api.dto.stats.DemandResponse.AgeBandDemand;
import com.kursbul.api.dto.stats.DemandResponse.BranchDemand;
import com.kursbul.api.dto.stats.DemandResponse.DayDemand;
import com.kursbul.api.dto.stats.DemandResponse.DistrictRef;
import com.kursbul.api.dto.stats.DemandResponse.PriceContext;
import com.kursbul.api.dto.stats.DemandResponse.UnmetDemand;
import com.kursbul.api.dto.stats.PeriodResponse;
import com.kursbul.api.dto.stats.PrivateCount;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.entity.stats.enums.AgeBand;
import com.kursbul.api.service.stats.DemandStatsService;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.search.MonthlyPriceSql;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.stats.StatsPrivacy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Demand insights (doc 10 section 1, doc 22): what families search for in the provider's districts, from the anonymous
 * {@code demand_daily} table. The districts are those of the provider's venues and service areas. Nothing here depends on a
 * course filter. Every count goes through {@link StatsPrivacy#single} and no grand totals are returned.
 */
@Service
public class DemandStatsServiceImpl implements DemandStatsService {

    static final int TOP = 10;
    /** An "unmet" branch-and-district: searches that found nothing, or on average at most this many courses. */
    static final int FEW_RESULTS = 2;
    /** Fewer other courses than this and the price comparison is hidden. */
    static final int MIN_COMPARABLE_COURSES = StatsPrivacy.MIN_GROUP;

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsEntitlements entitlements;
    private final Clock clock;
    private final PublicVisibilitySql publicSql;

    public DemandStatsServiceImpl(NamedParameterJdbcTemplate jdbc, StatsEntitlements entitlements, Clock clock, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.jdbc = jdbc;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public DemandResponse demand(UUID providerId, LocalDate from, LocalDate to) {
        entitlements.requireStats(providerId, StatsFeature.DEMAND_INSIGHTS);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        MapSqlParameterSource provider = new MapSqlParameterSource("provider", providerId);

        List<DistrictRef> districts = jdbc.query("select d.id, d.name, c.name as city from district d join city c on c.id = d.city_id "
                + "where d.id in (select district_id from location where provider_id = :provider "
                + "union select district_id from provider_service_area where provider_id = :provider) order by c.name, d.name, d.id", provider,
                (rs, i) -> new DistrictRef(rs.getInt("id"), rs.getString("name"), rs.getString("city")));
        List<PriceContext> price = priceContext(providerId);
        if (districts.isEmpty()) {
            return new DemandResponse(PeriodResponse.of(period), districts, List.of(), ageBands(Map.of()), List.of(), days(Map.of()),
                    new Accessibility(PrivateCount.of(0), null), price);
        }
        MapSqlParameterSource p = new MapSqlParameterSource("districts", districts.stream().map(DistrictRef::id).toList())
                .addValue("from", period.from()).addValue("to", period.to());
        String where = "dd.district_id in (:districts) and dd.day >= :from and dd.day <= :to";

        List<BranchDemand> branches = jdbc.query("select dd.branch_id, b.name_tr, sum(dd.search_count) as n from demand_daily dd "
                + "join branch b on b.id = dd.branch_id where " + where + " group by dd.branch_id, b.name_tr "
                + "order by n desc, b.name_tr limit " + TOP, p,
                (rs, i) -> new BranchDemand(rs.getInt("branch_id"), rs.getString("name_tr"), StatsPrivacy.single(rs.getLong("n"))));

        Map<AgeBand, Long> byAge = new EnumMap<>(AgeBand.class);
        jdbc.query("select dd.age_band, sum(dd.search_count) as n from demand_daily dd where " + where + " and dd.age_band is not null group by dd.age_band",
                p, rs -> {
            byAge.put(AgeBand.valueOf(rs.getString("age_band")), rs.getLong("n"));
        });

        List<UnmetDemand> unmet = jdbc.query("select dd.branch_id, b.name_tr, dd.district_id, d.name as district, sum(dd.search_count) as searches, "
                + "sum(dd.zero_result_count) as zero, sum(coalesce(dd.avg_result_count, 0) * dd.search_count) / nullif(sum(dd.search_count), 0) as avg "
                + "from demand_daily dd join branch b on b.id = dd.branch_id join district d on d.id = dd.district_id "
                + "where " + where + " and dd.branch_id is not null group by dd.branch_id, b.name_tr, dd.district_id, d.name "
                + "having sum(dd.zero_result_count) > 0 or sum(coalesce(dd.avg_result_count, 0) * dd.search_count) / nullif(sum(dd.search_count), 0) <= "
                + FEW_RESULTS + " order by sum(dd.zero_result_count) desc, sum(dd.search_count) desc, b.name_tr limit " + TOP, p, (rs, i) -> {
            long searches = rs.getLong("searches");
            boolean hidden = StatsPrivacy.single(searches).suppressed();
            return new UnmetDemand(rs.getInt("branch_id"), rs.getString("name_tr"), rs.getInt("district_id"), rs.getString("district"),
                    StatsPrivacy.single(searches), hidden ? PrivateCount.hidden() : StatsPrivacy.single(rs.getLong("zero")),
                    hidden ? null : rs.getBigDecimal("avg").setScale(1, RoundingMode.HALF_UP));
        });

        Map<Integer, Long> byDay = new java.util.HashMap<>();
        jdbc.query("select cast(extract(isodow from dd.day) as integer) as dow, sum(dd.search_count) as n from demand_daily dd where " + where
                + " group by 1", p, rs -> {
            byDay.put(rs.getInt("dow"), rs.getLong("n"));
        });

        long[] access = new long[2];
        jdbc.query("select coalesce(sum(dd.search_count) filter (where dd.used_disability_filter), 0) as with_filter, coalesce(sum(dd.search_count), 0) as total "
                + "from demand_daily dd where " + where, p, rs -> {
            access[0] = rs.getLong("with_filter");
            access[1] = rs.getLong("total");
        });
        PrivateCount withFilter = StatsPrivacy.single(access[0]);
        BigDecimal share = withFilter.suppressed() || access[1] == 0 ? null
                : BigDecimal.valueOf(access[0] * 100L).divide(BigDecimal.valueOf(access[1]), 1, RoundingMode.HALF_UP);

        return new DemandResponse(PeriodResponse.of(period), districts, branches, ageBands(byAge), unmet, days(byDay),
                new Accessibility(withFilter, share), price);
    }

    private static List<AgeBandDemand> ageBands(Map<AgeBand, Long> counts) {
        List<AgeBandDemand> out = new ArrayList<>();
        for (AgeBand band : AgeBand.values()) {
            out.add(new AgeBandDemand(band, StatsPrivacy.single(counts.getOrDefault(band, 0L))));
        }
        return out;
    }

    private static List<DayDemand> days(Map<Integer, Long> counts) {
        List<DayDemand> out = new ArrayList<>();
        for (int d = 1; d <= 7; d++) {
            out.add(new DayDemand(d, StatsPrivacy.single(counts.getOrDefault(d, 0L))));
        }
        return out;
    }

    /**
     * Each published venue course of the provider with a comparable monthly price, against the average of the other
     * providers' public courses of the same branch in the same district (only courses with a monthly price count; a free
     * course counts as 0). Fewer than 5 other courses: hidden, no average and no count.
     */
    private List<PriceContext> priceContext(UUID providerId) {
        MapSqlParameterSource p = new MapSqlParameterSource("provider", providerId);
        String mine = "select c.id, c.name, c.branch_id, l.district_id, round(cast(" + MonthlyPriceSql.EXPRESSION + " as numeric), 2) as monthly "
                + "from course c join location l on l.id = c.location_id " + MonthlyPriceSql.SESSIONS_JOIN + " "
                + "where c.provider_id = :provider and c.status = 'PUBLISHED' and c.location_mode = 'VENUE' and c.branch_id is not null";
        String others = "select c.branch_id, l.district_id, round(cast(" + MonthlyPriceSql.EXPRESSION + " as numeric), 2) as monthly "
                + "from course c join provider p on p.id = c.provider_id join location l on l.id = c.location_id " + MonthlyPriceSql.SESSIONS_JOIN + " "
                + "where " + publicSql.coursePublic() + " and c.provider_id <> :provider and c.location_mode = 'VENUE' and c.branch_id is not null "
                + "and exists (select 1 from mine m where m.branch_id = c.branch_id and m.district_id = l.district_id)";
        return jdbc.query("with mine as (" + mine + "), others as (" + others + ") "
                + "select m.id, m.name, m.branch_id, b.name_tr, m.district_id, d.name as district, m.monthly, "
                + "(select count(o.monthly) from others o where o.branch_id = m.branch_id and o.district_id = m.district_id) as n, "
                + "(select avg(o.monthly) from others o where o.branch_id = m.branch_id and o.district_id = m.district_id) as avg "
                + "from mine m join branch b on b.id = m.branch_id join district d on d.id = m.district_id where m.monthly is not null "
                + "order by m.name, m.id", p, (rs, i) -> {
            long n = rs.getLong("n");
            boolean hidden = n < MIN_COMPARABLE_COURSES;
            return new PriceContext(rs.getObject("id", UUID.class), rs.getString("name"), rs.getInt("branch_id"), rs.getString("name_tr"),
                    rs.getInt("district_id"), rs.getString("district"), rs.getBigDecimal("monthly"),
                    hidden ? null : rs.getBigDecimal("avg").setScale(2, RoundingMode.HALF_UP), hidden ? null : n, hidden);
        });
    }
}
