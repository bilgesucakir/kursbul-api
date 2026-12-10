package com.kursbul.api.service.search;

import com.kursbul.api.dto.search.ClusterZoomRequest;
import com.kursbul.api.dto.search.CourseMapClustersResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.MapBoundsRequest;

/**
 * Clusters of the course map (doc 18 "Map clusters"): the venue points of the map grouped into grid cells in the database, for wide views
 * where {@link CourseMapService} refuses the area. The same filters ({@code CourseFilters}), the same visibility and the same "only exact
 * venues" rule as the map. The area is optional here (none = everywhere, a bounding box of any size, a place, or a point and radius).
 */
public interface CourseMapClusterService {

    CourseMapClustersResponse clusters(CourseSearchRequest r, MapBoundsRequest box, ClusterZoomRequest zoom);
}
