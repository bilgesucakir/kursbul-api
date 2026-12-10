package com.kursbul.api.service.search.impl;

import com.kursbul.api.config.MapProperties;
import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.dto.search.CourseMapResponse;
import com.kursbul.api.dto.search.CourseMapResponse.MapCourse;
import com.kursbul.api.dto.search.CourseMapResponse.Pin;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.MapBoundsRequest;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.search.CourseMapService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.util.search.CourseFilters;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.search.PublicVisibility;
import com.kursbul.api.util.search.SqlWhere;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Courses on a map (doc 18 "Courses on a map"). The same filters as the public search ({@link CourseFilters}) and the same
 * visibility ({@link PublicVisibility}), plus exactly one area (near a point, a place, or a bounding box).
 * <p><b>Rule (owner decision 2026-12-05):</b> only precise locations are on the map. A course is on the map only when its venue has
 * {@code show_exact_address = true} and a real point. A venue whose address is hidden is never on the map (the client shows such courses in the
 * list search), so no hidden point or district centre is ever sent. {@code location.geo} is NOT NULL and holds the district centre when the
 * provider gave no coordinates, so a venue whose point equals its district centre (within 1 m) counts as having no real point. Online, "to be
 * agreed", home-visit and outdoor courses have no venue and are not on the map.
 */
@Service
public class CourseMapServiceImpl implements CourseMapService {


    /** A box may be at most this many degrees high (about 165 km) and wide (about 170 km at Turkey's latitudes). */
    static final double MAX_BOX_LAT_DEGREES = 1.5;
    static final double MAX_BOX_LNG_DEGREES = 2.0;

    /** The point of a pin: the venue point (only exact-address venues with a real point reach the query result). */
    private static final String PIN_GEOGRAPHY = "l.geo";
    private static final String PIN_LAT = "ST_Y(cast(" + PIN_GEOGRAPHY + " as geometry))";
    private static final String PIN_LNG = "ST_X(cast(" + PIN_GEOGRAPHY + " as geometry))";

    private final CourseCardQueries queries;
    private final MapProperties limits;
    private final PublicVisibilitySql publicSql;

    public CourseMapServiceImpl(CourseCardQueries queries, MapProperties limits, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.limits = limits;
        this.queries = queries;
    }

    private enum Area { NEAR, PLACE, BOX }

    @Override
    @Transactional(readOnly = true)
    public CourseMapResponse map(CourseSearchRequest r, MapBoundsRequest box) {
        if (Boolean.TRUE.equals(CourseFilters.onlineChoice(r))) {
            throw bad("ONLINE_NOT_ON_MAP", "Online courses have no place on a map.");
        }
        List<String> tokens = CourseFilters.tokens(r.q());
        boolean hasOrigin = CourseFilters.checkLocation(r);
        CourseFilters.checkRanges(r);
        Area area = chooseArea(r, box, hasOrigin);

        SqlWhere w = new SqlWhere();
        CourseFilters.apply(w, r, hasOrigin, tokens);
        w.add("c.location_mode = 'VENUE'");
        w.add("l.id is not null");
        // geo is NOT NULL and holds the district centre when the provider gave no coordinates; has_coordinates (V22) says the point is real.
        w.add("l.show_exact_address and l.has_coordinates");
        String orderBy = "c.published_at desc, c.id";
        if (area == Area.NEAR) {
            w.params().addValue("lat", r.lat().doubleValue());
            w.params().addValue("lng", r.lng().doubleValue());
            // Nearest pin first.
            orderBy = "ST_Distance(" + PIN_GEOGRAPHY + ", " + CourseCardQueries.originPoint() + "), c.published_at desc, c.id";
        } else if (area == Area.BOX) {
            // Tested against the venue point (only exact venues are in the query).
            w.add("ST_Intersects(cast(" + PIN_GEOGRAPHY + " as geometry), ST_MakeEnvelope(" + w.bind(box.minLng().doubleValue()) + ", "
                    + w.bind(box.minLat().doubleValue()) + ", " + w.bind(box.maxLng().doubleValue()) + ", " + w.bind(box.maxLat().doubleValue())
                    + ", 4326))");
        }

        MapSqlParameterSource params = w.params();
        params.addValue("limit", limits.maxCourses() + 1);
        String sql = "select c.id, c.name, c.type, c.custom_branch_name, c.is_free, b.id as branch_id, b.slug as b_slug, "
                + "b.name_tr as b_name_tr, b.name_en as b_name_en, p.name as provider_name, "
                + PIN_LAT + " as pin_lat, " + PIN_LNG + " as pin_lng, "
                + "round(cast(" + CourseCardQueries.MONTHLY_PRICE + " as numeric), 2) as monthly" + ", " + CourseCardQueries.THUMB_KEY_COLUMN
                + CourseCardQueries.FROM + "where " + publicSql.coursePublic() + w.sql() + " order by " + orderBy + " limit :limit";
        List<Row> rows = queries.jdbc().query(sql, params, (rs, i) -> Row.read(rs, queries::thumbnailUrl));
        return group(rows);
    }

    // ---------------------------------------------------------------- area

    /** Exactly one of: a point (lat, lng), a place (cityId / districtId / neighborhoodId), or a bounding box. */
    private static Area chooseArea(CourseSearchRequest r, MapBoundsRequest box, boolean hasOrigin) {
        if (box.any() && !box.complete()) {
            throw bad("BOUNDS_INCOMPLETE", "Send all four of minLat, minLng, maxLat and maxLng, or none.");
        }
        boolean place = r.cityId() != null || r.districtId() != null || r.neighborhoodId() != null;
        int forms = (hasOrigin ? 1 : 0) + (place ? 1 : 0) + (box.complete() ? 1 : 0);
        if (forms == 0) {
            throw bad("AREA_REQUIRED", "Choose an area: lat and lng, cityId or districtId, or a bounding box.");
        }
        if (forms > 1) {
            throw bad("AREA_AMBIGUOUS", "Send only one area: lat and lng, a place, or a bounding box.");
        }
        if (box.complete()) {
            double height = box.maxLat().subtract(box.minLat()).doubleValue();
            double width = box.maxLng().subtract(box.minLng()).doubleValue();
            if (height <= 0 || width <= 0) {
                throw bad("INVALID_RANGE", "A maximum or end value is smaller than its minimum or start value.");
            }
            if (height > MAX_BOX_LAT_DEGREES || width > MAX_BOX_LNG_DEGREES) {
                throw bad("AREA_TOO_LARGE", "The box is too large. Zoom in.");
            }
            return Area.BOX;
        }
        return hasOrigin ? Area.NEAR : Area.PLACE;
    }

    private static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    // ---------------------------------------------------------------- grouping

    private record PinKey(double lat, double lng) {
    }

    private static final class Group {
        int count;
        final List<MapCourse> courses = new ArrayList<>();
    }

    /** Courses with the same coordinate become one pin. */
    private CourseMapResponse group(List<Row> rows) {
        boolean truncated = rows.size() > limits.maxCourses();
        Map<PinKey, Group> pins = new LinkedHashMap<>();
        int courseCount = 0;
        for (Row row : rows.subList(0, Math.min(rows.size(), limits.maxCourses()))) {
            PinKey key = new PinKey(row.lat, row.lng);
            Group g = pins.get(key);
            if (g == null) {
                if (pins.size() >= limits.maxPins()) {
                    truncated = true;
                    continue;
                }
                g = new Group();
                pins.put(key, g);
            }
            g.count++;
            courseCount++;
            if (g.courses.size() < Pin.MAX_COURSES_PER_PIN) {
                g.courses.add(row.course);
            }
        }
        List<Pin> out = new ArrayList<>(pins.size());
        pins.forEach((k, g) -> out.add(new Pin(k.lat(), k.lng(), g.count, List.copyOf(g.courses))));
        return new CourseMapResponse(out, out.size(), courseCount, truncated);
    }

    private static final class Row {
        double lat;
        double lng;
        MapCourse course;

        static Row read(ResultSet rs, java.util.function.Function<String, String> thumbnail) throws SQLException {
            Row r = new Row();
            r.lat = rs.getDouble("pin_lat");
            r.lng = rs.getDouble("pin_lng");
            int branchId = rs.getInt("branch_id");
            NamedRefResponse branch = rs.wasNull() ? null
                    : new NamedRefResponse(branchId, rs.getString("b_slug"), rs.getString("b_name_tr"), rs.getString("b_name_en"));
            boolean free = rs.getBoolean("is_free");
            BigDecimal monthly = free ? null : rs.getBigDecimal("monthly");
            r.course = new MapCourse(rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("provider_name"),
                    CourseType.valueOf(rs.getString("type")), branch, rs.getString("custom_branch_name"), free, monthly,
                    thumbnail.apply(rs.getString("thumb_key")));
            return r;
        }
    }
}
