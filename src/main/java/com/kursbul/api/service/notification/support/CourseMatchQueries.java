package com.kursbul.api.service.notification.support;

import com.kursbul.api.service.search.support.PublicVisibilitySql;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Finds, for the weekly {@code NEW_COURSE_MATCH} digest (doc 06, doc 20), the accounts that did not switch it off (on by default) and the number of public courses
 * published in a window in their interested branches. When the account has a location preference (home district and / or city) a course must
 * also be there, by the same rule as the search with {@code districtId} / {@code cityId} (doc 18): a venue course whose venue is in it, or a
 * client-home / outdoors course whose provider serves it; online courses are then left out, as in the search the digest opens. Read in pages
 * by account id (keyset); every value is a bound parameter.
 */
@Component
public class CourseMatchQueries {

    /** One account with at least one matching course. {@code branchIds}: the branches of the matching courses, sorted. */
    public record Match(UUID accountId, int courseCount, List<Integer> branchIds, Integer districtId, Integer cityId) {
    }

    private static final UUID FIRST = new UUID(0L, 0L);

    private static final String PLACE = """
            ((a.home_district_id is null and a.home_city_id is null)
             or (c.location_mode = 'VENUE'
                 and (a.home_district_id is null or l.district_id = a.home_district_id)
                 and (a.home_city_id is null or d.city_id = a.home_city_id))
             or (c.location_mode in ('CLIENT_HOME', 'OUTDOORS') and exists (
                 select 1 from provider_service_area sa join district sd on sd.id = sa.district_id
                 where sa.provider_id = c.provider_id
                   and (a.home_district_id is null or sa.district_id = a.home_district_id)
                   and (a.home_city_id is null or sd.city_id = a.home_city_id))))
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final String sql;

    public CourseMatchQueries(NamedParameterJdbcTemplate jdbc, PublicVisibilitySql visibility) {
        this.jdbc = jdbc;
        this.sql = """
                select a.id as account_id, a.home_district_id, a.home_city_id,
                       count(distinct c.id) as course_count, string_agg(distinct c.branch_id::text, ',') as branch_ids
                from account a
                join account_branch_interest abi on abi.account_id = a.id
                join course c on c.branch_id = abi.branch_id
                join provider p on p.id = c.provider_id
                left join location l on l.id = c.location_id
                left join district d on d.id = l.district_id
                where a.status = 'ACTIVE' and a.id > :after
                  and not exists (select 1 from notification_preference np where np.account_id = a.id
                      and np.notification_type = 'NEW_COURSE_MATCH' and np.channel = 'PUSH' and not np.enabled)
                  and c.published_at >= :from and c.published_at < :to
                """ + "  and " + visibility.coursePublic() + "\n  and " + PLACE + """
                group by a.id, a.home_district_id, a.home_city_id
                order by a.id
                limit :limit
                """;
    }

    /** The next page of matches after {@code after} (null for the first page), at most {@code limit}. */
    public List<Match> page(OffsetDateTime from, OffsetDateTime to, UUID after, int limit) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("after", after == null ? FIRST : after)
                .addValue("from", from)
                .addValue("to", to)
                .addValue("limit", limit);
        return jdbc.query(sql, params, (rs, i) -> map(rs));
    }

    private static Match map(ResultSet rs) throws SQLException {
        List<Integer> branches = new ArrayList<>();
        String ids = rs.getString("branch_ids");
        if (ids != null) {
            for (String s : ids.split(",")) {
                branches.add(Integer.valueOf(s));
            }
        }
        branches.sort(null);
        return new Match(rs.getObject("account_id", UUID.class), rs.getInt("course_count"), List.copyOf(branches),
                (Integer) rs.getObject("home_district_id"), (Integer) rs.getObject("home_city_id"));
    }
}
