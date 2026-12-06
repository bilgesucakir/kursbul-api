package com.kursbul.api.service.search.impl;

import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.ProviderContactResponse;
import com.kursbul.api.dto.search.PublicCourseResponse;
import com.kursbul.api.dto.search.PublicTransitStopResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.search.PublicCourseService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.util.search.PublicTransitStops;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The public page of one course (doc 18). A course that is not public (draft, archived, provider not active) answers
 * exactly like one that does not exist: 404 COURSE_NOT_FOUND, so existence is not leaked.
 */
@Service
public class    PublicCourseServiceImpl implements PublicCourseService {

    private final CourseCardQueries queries;
    private final ImageViews images;

    public PublicCourseServiceImpl(CourseCardQueries queries, ImageViews images) {
        this.queries = queries;
        this.images = images;
    }

    @Override
    @Transactional(readOnly = true)
    public PublicCourseResponse get(UUID courseId) {
        List<CourseCardResponse> found = queries.fetch(" and c.id = :courseId", "0", false, "c.id",
                new MapSqlParameterSource("courseId", courseId), 1, 0);
        if (found.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
        CourseCardResponse card = found.get(0);
        MapSqlParameterSource p = new MapSqlParameterSource("id", courseId);
        // Only fields written for the public page. The venue address, label and coordinates are not selected.
        return queries.jdbc().query("select c.description, c.adaptations_text, c.companion_allowed, c.disability_other_text, "
                + "c.health_warnings, c.health_report_required, c.equipment_needed, c.equipment_provided, c.equipment_buy, "
                + "c.equipment_rent, c.equipment_description, c.equipment_cost_note, c.has_other_fees, c.price_notes, "
                + "c.instructor_count, c.instructor_names, c.location_id is not null as has_venue, c.location_id, l.show_exact_address as venue_shown, l.other_accessibility_text, "
                + "pr.phone as provider_phone, pr.email as provider_email "
                + "from course c join provider pr on pr.id = c.provider_id left join location l on l.id = c.location_id where c.id = :id", p, rs -> {
            rs.next();
            boolean hasVenue = rs.getBoolean("has_venue");
            boolean venueShown = rs.getBoolean("venue_shown");
            UUID locationId = rs.getObject("location_id", UUID.class);
            int instructorCount = rs.getInt("instructor_count");
            Integer instructors = rs.wasNull() ? null : instructorCount;
            return new PublicCourseResponse(card, new ProviderContactResponse(rs.getString("provider_phone"), rs.getString("provider_email")),
                    rs.getString("description"), rs.getString("adaptations_text"),
                    (Boolean) rs.getObject("companion_allowed"), disabilityTypes(p), rs.getString("disability_other_text"),
                    rs.getString("health_warnings"), rs.getBoolean("health_report_required"), rs.getBoolean("equipment_needed"),
                    (Boolean) rs.getObject("equipment_provided"), (Boolean) rs.getObject("equipment_buy"),
                    (Boolean) rs.getObject("equipment_rent"), rs.getString("equipment_description"),
                    rs.getString("equipment_cost_note"), rs.getBoolean("has_other_fees"), otherFees(p), rs.getString("price_notes"),
                    instructors, rs.getString("instructor_names"), hasVenue ? accessibility(p) : null,
                    hasVenue ? rs.getString("other_accessibility_text") : null, transitStops(p),
                    images.coursePhotos(courseId),
                    // A photo of the building would reveal a hidden venue: only a venue that shows its exact address (doc 25).
                    venueShown && locationId != null ? images.locationPhotos(List.of(locationId)).getOrDefault(locationId, List.of()) : List.of());
        });
    }

    /** Saved stops of the course venue, only when the venue shows its exact address (stops would reveal the place of a hidden venue). */
    private List<PublicTransitStopResponse> transitStops(MapSqlParameterSource p) {
        List<PublicTransitStopResponse> out = new ArrayList<>();
        queries.jdbc().query("select " + PublicTransitStops.COLUMNS + " from location_transit_stop s join location l on l.id = s.location_id "
                + "join course c on c.location_id = l.id where c.id = :id and " + PublicTransitStops.VISIBLE + " order by " + PublicTransitStops.ORDER, p, rs -> {
            out.add(PublicTransitStops.read(rs));
        });
        return out;
    }

    private List<DisabilityType> disabilityTypes(MapSqlParameterSource p) {
        List<DisabilityType> out = new ArrayList<>();
        queries.jdbc().query("select disability_type from course_disability_type where course_id = :id order by disability_type", p,
                rs -> {
                    out.add(DisabilityType.valueOf(rs.getString("disability_type")));
                });
        return out;
    }

    private List<String> otherFees(MapSqlParameterSource p) {
        return queries.jdbc().queryForList("select name from course_other_fee where course_id = :id order by sort_order, name", p, String.class);
    }

    private Map<AccessibilityFeature, Boolean> accessibility(MapSqlParameterSource p) {
        Map<AccessibilityFeature, Boolean> out = new EnumMap<>(AccessibilityFeature.class);
        queries.jdbc().query("select la.feature, la.available from location_accessibility la join course c on c.location_id = la.location_id "
                + "where c.id = :id", p, rs -> {
            out.put(AccessibilityFeature.valueOf(rs.getString("feature")), rs.getBoolean("available"));
        });
        return out;
    }
}
