package com.kursbul.api.service.search;

import com.kursbul.api.dto.search.CourseMapResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.MapBoundsRequest;
import com.kursbul.api.util.search.CourseFilters;
import com.kursbul.api.util.search.PublicVisibility;

/**
 * Courses on a map (doc 18 "Courses on a map"). The same filters as the public search ({@link CourseFilters}) and the same
 * visibility ({@link PublicVisibility}), plus exactly one area (near a point, a place, or a bounding box).
 * <p><b>Rule (owner decision 2026-12-05):</b> only precise locations are on the map. A course is on the map only when its venue has
 * {@code show_exact_address = true} and a real point. A venue whose address is hidden is never on the map (the client shows such courses in the
 * list search), so no hidden point or district centre is ever sent. {@code location.geo} is NOT NULL and holds the district centre when the
 * provider gave no coordinates, so a venue whose point equals its district centre (within 1 m) counts as having no real point. Online, "to be
 * agreed", home-visit and outdoor courses have no venue and are not on the map.
 */
public interface CourseMapService {

    CourseMapResponse map(CourseSearchRequest r, MapBoundsRequest box);
}
