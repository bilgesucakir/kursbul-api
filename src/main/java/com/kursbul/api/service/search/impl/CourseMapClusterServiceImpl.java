package com.kursbul.api.service.search.impl;

import com.kursbul.api.config.MapProperties;
import com.kursbul.api.dto.search.ClusterZoomRequest;
import com.kursbul.api.dto.search.CourseMapClustersResponse;
import com.kursbul.api.dto.search.CourseMapClustersResponse.Cluster;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.MapBoundsRequest;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.search.CourseMapClusterService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.search.CourseFilters;
import com.kursbul.api.util.search.SqlWhere;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Map clusters (doc 18 "Map clusters"). The visible venue points (only {@code show_exact_address and has_coordinates} venues of public,
 * in-person courses) are grouped in SQL into a grid of {@code 80 / 2^zoom} degrees; nothing is loaded row by row. Two steps in one query:
 * first the distinct venue points with their number of distinct courses, then the cells (average point, bounds, sums). A course has one
 * venue, so summing the courses of the points gives the distinct courses of the cell.
 */
@Service
public class CourseMapClusterServiceImpl implements CourseMapClusterService {

    /** Zooms above this use the cell size of this zoom (about 0.0012 degrees, 130 m). */
    static final int MAX_USED_ZOOM = 16;
    /** Cell size in degrees at zoom 0. */
    static final double CELL_AT_ZOOM_0 = 80.0;

    private static final String POINT_GEOGRAPHY = "l.geo";
    private static final String POINT_LAT = "ST_Y(cast(" + POINT_GEOGRAPHY + " as geometry))";
    private static final String POINT_LNG = "ST_X(cast(" + POINT_GEOGRAPHY + " as geometry))";

    private final CourseCardQueries queries;
    private final MapProperties limits;
    private final PublicVisibilitySql publicSql;

    public CourseMapClusterServiceImpl(CourseCardQueries queries, MapProperties limits, PublicVisibilitySql publicSql) {
        this.queries = queries;
        this.limits = limits;
        this.publicSql = publicSql;
    }

    /** The cell size in degrees of a zoom (zoom 5 is 2.5, zoom 8 is 0.3125); zooms above 16 are used as 16. */
    static double cellSize(int zoom) {
        return CELL_AT_ZOOM_0 / (double) (1L << Math.min(zoom, MAX_USED_ZOOM));
    }

    @Override
    @Transactional(readOnly = true)
    public CourseMapClustersResponse clusters(CourseSearchRequest r, MapBoundsRequest box, ClusterZoomRequest zoom) {
        if (Boolean.TRUE.equals(CourseFilters.onlineChoice(r))) {
            throw bad("ONLINE_NOT_ON_MAP", "Online courses have no place on a map.");
        }
        List<String> tokens = CourseFilters.tokens(r.q());
        boolean hasOrigin = CourseFilters.checkLocation(r);
        CourseFilters.checkRanges(r);
        boolean place = r.cityId() != null || r.districtId() != null || r.neighborhoodId() != null;
        boolean useBox = checkBox(box);
        if ((hasOrigin ? 1 : 0) + (place ? 1 : 0) + (useBox ? 1 : 0) > 1) {
            throw bad("AREA_AMBIGUOUS", "Send only one area: lat and lng, a place, or a bounding box (or none).");
        }

        SqlWhere w = new SqlWhere();
        CourseFilters.apply(w, r, hasOrigin, tokens);
        w.add("c.location_mode = 'VENUE'");
        w.add("l.id is not null");
        // Same rule as the map: geo holds the district centre without a real pin; has_coordinates says the point is the provider's own.
        w.add("l.show_exact_address and l.has_coordinates");
        if (hasOrigin) {
            w.params().addValue("lat", r.lat().doubleValue());
            w.params().addValue("lng", r.lng().doubleValue());
        }
        if (useBox) {
            w.add("ST_Intersects(cast(" + POINT_GEOGRAPHY + " as geometry), ST_MakeEnvelope(" + w.bind(box.minLng().doubleValue()) + ", "
                    + w.bind(box.minLat().doubleValue()) + ", " + w.bind(box.maxLng().doubleValue()) + ", " + w.bind(box.maxLat().doubleValue())
                    + ", 4326))");
        }

        MapSqlParameterSource params = w.params();
        params.addValue("cell", cellSize(zoom.zoom()));
        params.addValue("limit", limits.maxClusters() + 1);
        String sql = "select floor(pt.lat / cast(:cell as double precision)) as gy, floor(pt.lng / cast(:cell as double precision)) as gx, "
                + "avg(pt.lat) as lat, avg(pt.lng) as lng, sum(pt.courses) as course_count, count(*) as venue_count, "
                + "min(pt.lat) as min_lat, min(pt.lng) as min_lng, max(pt.lat) as max_lat, max(pt.lng) as max_lng "
                + "from (select " + POINT_LAT + " as lat, " + POINT_LNG + " as lng, count(distinct c.id) as courses"
                + CourseCardQueries.FROM + "where " + publicSql.coursePublic() + w.sql() + " group by 1, 2) pt "
                + "group by 1, 2 order by course_count desc, gy, gx limit :limit";
        List<Cluster> rows = queries.jdbc().query(sql, params, (rs, i) -> new Cluster(rs.getDouble("lat"), rs.getDouble("lng"),
                (int) rs.getLong("course_count"), (int) rs.getLong("venue_count"), rs.getDouble("min_lat"), rs.getDouble("min_lng"),
                rs.getDouble("max_lat"), rs.getDouble("max_lng")));

        boolean truncated = rows.size() > limits.maxClusters();
        List<Cluster> out = new ArrayList<>(rows.subList(0, Math.min(rows.size(), limits.maxClusters())));
        int courses = 0;
        int venues = 0;
        for (Cluster c : out) {
            courses += c.courseCount();
            venues += c.venueCount();
        }
        return new CourseMapClustersResponse(out, out.size(), courses, venues, truncated);
    }

    /** True when a complete box was sent (no size limit here); a partial box is 400, and min must be below max. */
    private static boolean checkBox(MapBoundsRequest box) {
        if (box.any() && !box.complete()) {
            throw bad("BOUNDS_INCOMPLETE", "Send all four of minLat, minLng, maxLat and maxLng, or none.");
        }
        if (!box.complete()) {
            return false;
        }
        if (box.maxLat().compareTo(box.minLat()) <= 0 || box.maxLng().compareTo(box.minLng()) <= 0) {
            throw bad("INVALID_RANGE", "A maximum or end value is smaller than its minimum or start value.");
        }
        return true;
    }

    private static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
