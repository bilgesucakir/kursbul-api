package com.kursbul.api.service.tracking.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.entity.common.enums.Gender;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.stats.SearchLogEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.reference.CityRepository;
import com.kursbul.api.repository.reference.DistrictRepository;
import com.kursbul.api.repository.stats.SearchLogRepository;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.service.tracking.TrackingService;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.tracking.SearchLogFilters;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Anonymous tracking (doc 10 section 3, doc 22): the funnel counters of {@code course_daily_counter} and the
 * {@code search_log} rows. Nothing personal is stored: no account id, no IP address, no free text, no coordinates.
 * <p>Every counter change is ONE statement ({@code insert ... on conflict do update}), also for the 20 or 50 cards of a
 * search page, so tracking adds one round trip to a search. Callers on the public read routes catch failures: a
 * tracking problem must never break a search or a course page.
 */
@Service
public class TrackingServiceImpl implements TrackingService {

    /** The district of a near-me point is the nearest district centre, but only within this distance (metres). */
    static final double NEAREST_DISTRICT_MAX_METRES = 30_000;

    private final NamedParameterJdbcTemplate jdbc;
    private final PublicVisibilityChecker visibility;
    private final SearchLogRepository searchLog;
    private final CityRepository cities;
    private final DistrictRepository districts;
    private final Clock clock;

    public TrackingServiceImpl(NamedParameterJdbcTemplate jdbc, PublicVisibilityChecker visibility, SearchLogRepository searchLog,
                               CityRepository cities, DistrictRepository districts, Clock clock) {
        this.jdbc = jdbc;
        this.visibility = visibility;
        this.searchLog = searchLog;
        this.cities = cities;
        this.districts = districts;
        this.clock = clock;
    }

    /** The counter columns that can be raised. The column name in the SQL always comes from here, never from a client. */
    private enum Counter {
        IMPRESSIONS("impressions"),
        PAGE_VIEWS("page_views"),
        CONTACT_TAPS("contact_taps"),
        APPLY_STARTS("apply_starts");

        private final String column;

        Counter(String column) {
            this.column = column;
        }
    }

    // ---------------------------------------------------------------- public search

    /** After a course search: one search_log row (first page only) and one impression for each returned card. */
    @Override
    @Transactional
    public void afterSearch(CourseSearchRequest request, PageResponse<CourseCardResponse> result) {
        bump(result.items().stream().map(CourseCardResponse::id).toList(), Counter.IMPRESSIONS);
        if (request.page() == null || request.page() == 0) {
            writeSearchLog(request, result.totalElements());
        }
    }

    /** After a public course page was served: one page view. Provider pages are not counted (doc 22). */
    @Override
    @Transactional
    public void pageView(UUID courseId) {
        bump(List.of(courseId), Counter.PAGE_VIEWS);
    }

    // ---------------------------------------------------------------- beacons

    @Override
    @Transactional
    public void contactTap(UUID courseId) {
        requirePublic(courseId);
        bump(List.of(courseId), Counter.CONTACT_TAPS);
    }

    @Override
    @Transactional
    public void applyStart(UUID courseId) {
        requirePublic(courseId);
        bump(List.of(courseId), Counter.APPLY_STARTS);
    }

    private void requirePublic(UUID courseId) {
        if (!visibility.courseIsPublic(courseId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
    }

    // ---------------------------------------------------------------- counters

    /** One batched upsert for all courses (sorted, so two concurrent batches lock rows in the same order). */
    private void bump(Collection<UUID> courseIds, Counter counter) {
        List<UUID> ids = new ArrayList<>(new LinkedHashSet<>(courseIds));
        if (ids.isEmpty()) {
            return;
        }
        ids.sort(null);
        MapSqlParameterSource p = new MapSqlParameterSource("day", StatsDays.today(clock));
        StringBuilder values = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            values.append(i == 0 ? "" : ", ").append("(:c").append(i).append(", :day, 1)");
            p.addValue("c" + i, ids.get(i));
        }
        String col = counter.column;
        jdbc.update("insert into course_daily_counter (course_id, day, " + col + ") values " + values
                + " on conflict (course_id, day) do update set " + col + " = course_daily_counter." + col + " + 1", p);
    }

    // ---------------------------------------------------------------- search log

    private void writeSearchLog(CourseSearchRequest r, long total) {
        SearchLogEntity row = new SearchLogEntity();
        row.setOccurredAt(clock.instant());
        Integer[] place = place(r);
        if (place[0] != null) {
            row.setCity(cities.getReferenceById(place[0]));
        }
        if (place[1] != null) {
            row.setDistrict(districts.getReferenceById(place[1]));
        }
        if (r.branchIds() != null && !r.branchIds().isEmpty()) {
            row.setBranchIds(new ArrayList<>(new LinkedHashSet<>(r.branchIds())));
        }
        row.setAge(r.age() == null ? null : r.age().shortValue());
        if (r.gender() == CourseGender.MALE) {
            row.setGender(Gender.MALE);
        } else if (r.gender() == CourseGender.FEMALE) {
            row.setGender(Gender.FEMALE);
        }
        boolean hadText = r.q() != null && !r.q().isBlank();
        row.setFilters(SearchLogFilters.of(r, hadText));
        row.setResultCount((int) Math.min(total, Integer.MAX_VALUE));
        searchLog.save(row);
    }

    /**
     * The city and district of a search: the chosen place (district, else the district of the neighbourhood, else only
     * the city), otherwise the nearest district centre of a near-me point within 30 km. The point itself is used only for
     * this lookup. Values that are not known ids are ignored. Result: {cityId, districtId}, either may be null.
     */
    private Integer[] place(CourseSearchRequest r) {
        if (r.districtId() != null) {
            Integer[] found = lookup("select city_id, id from district where id = :id", new MapSqlParameterSource("id", r.districtId()));
            if (found != null) {
                return found;
            }
        }
        if (r.neighborhoodId() != null) {
            Integer[] found = lookup("select d.city_id, d.id from neighborhood n join district d on d.id = n.district_id where n.id = :id",
                    new MapSqlParameterSource("id", r.neighborhoodId()));
            if (found != null) {
                return found;
            }
        }
        if (r.cityId() != null) {
            Integer[] found = lookup("select id, cast(null as integer) from city where id = :id", new MapSqlParameterSource("id", r.cityId()));
            if (found != null) {
                return found;
            }
        }
        if (r.lat() != null && r.lng() != null) {
            MapSqlParameterSource p = new MapSqlParameterSource().addValue("lat", r.lat().doubleValue()).addValue("lng", r.lng().doubleValue())
                    .addValue("max", NEAREST_DISTRICT_MAX_METRES);
            Integer[] found = lookup("select d.city_id, d.id from district d where d.centroid is not null "
                    + "and ST_DWithin(d.centroid, cast(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326) as geography), :max) "
                    + "order by ST_Distance(d.centroid, cast(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326) as geography)) limit 1", p);
            if (found != null) {
                return found;
            }
        }
        return new Integer[] {null, null};
    }

    private Integer[] lookup(String sql, MapSqlParameterSource p) {
        List<Integer[]> rows = jdbc.query(sql, p, (rs, i) -> new Integer[] {(Integer) rs.getObject(1), (Integer) rs.getObject(2)});
        return rows.isEmpty() ? null : rows.get(0);
    }
}
