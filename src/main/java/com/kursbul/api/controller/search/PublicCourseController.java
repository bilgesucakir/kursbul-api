package com.kursbul.api.controller.search;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.ClusterZoomRequest;
import com.kursbul.api.dto.search.CourseMapClustersResponse;
import com.kursbul.api.dto.search.CourseMapResponse;
import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.MapBoundsRequest;
import com.kursbul.api.dto.search.PublicCourseResponse;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.search.CourseMapClusterService;
import com.kursbul.api.service.search.CourseMapService;
import com.kursbul.api.service.search.CourseSearchService;
import com.kursbul.api.service.search.PublicCourseService;
import com.kursbul.api.service.tracking.TrackingService;
import com.kursbul.api.util.ClientIp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public course search and course page (doc 18). No token needed (and a token is ignored); read only for the visitor. Both
 * routes are on the public list in {@code SecurityConfig}. Rate limited per IP.
 * <p>Every answer is also counted anonymously (doc 22): a search writes one search_log row and one impression per card, a
 * course page one page view. This runs after the answer is built, in its own transaction (the search itself is read only),
 * and a failure of the counting is logged without data and never changes the answer.
 */
@Tag(name = "Search", description = "Public course search and course pages (no login needed)")
@RestController
@RequestMapping(path = "/api/v1/courses", produces = MediaType.APPLICATION_JSON_VALUE)
public class PublicCourseController {

    private static final Logger log = LoggerFactory.getLogger(PublicCourseController.class);

    private final CourseSearchService search;
    private final CourseMapService map;
    private final CourseMapClusterService clusters;
    private final PublicCourseService courses;
    private final TrackingService tracking;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public PublicCourseController(CourseSearchService search, CourseMapService map, CourseMapClusterService clusters, PublicCourseService courses, TrackingService tracking,
                                  RateLimiter limiter, RateLimitProperties limits) {
        this.search = search;
        this.map = map;
        this.clusters = clusters;
        this.courses = courses;
        this.tracking = tracking;
        this.limiter = limiter;
        this.limits = limits;
    }

    @Operation(summary = "Search published courses: filters, near me or chosen place, text, sort, paging (public)")
    @GetMapping("/search")
    public PageResponse<CourseCardResponse> search(@Valid CourseSearchRequest request, HttpServletRequest http) {
        limiter.check("search-ip", ClientIp.of(http), limits.searchPerIp(), limits.publicReadWindow());
        PageResponse<CourseCardResponse> result = search.search(request);
        try {
            tracking.afterSearch(request, result);
        } catch (RuntimeException e) {
            log.warn("Search tracking failed: {}", e.getClass().getSimpleName());
        }
        return result;
    }

    @Operation(summary = "Pins for a map: the search filters plus one area (near a point, a place or a bounding box). "
            + "Only venues that show their exact address are on the map (public)")
    @GetMapping("/map")
    public CourseMapResponse map(@Valid CourseSearchRequest request, @Valid MapBoundsRequest bounds, HttpServletRequest http) {
        limiter.check("map-ip", ClientIp.of(http), limits.mapPerIp(), limits.publicReadWindow());
        // Not counted (no impressions, no search_log): panning and zooming send many requests that are not searches (doc 18).
        return map.map(request, bounds);
    }

    @Operation(summary = "Clusters of map pins for wide views: counts and coordinates per grid cell (zoom 0 to 22). The same filters as the map; "
            + "the area is optional (none, a box of any size, a place or a point). Only exact-address venues (public)")
    @GetMapping("/map/clusters")
    public CourseMapClustersResponse mapClusters(@Valid CourseSearchRequest request, @Valid MapBoundsRequest bounds, @Valid ClusterZoomRequest zoom,
                                                 HttpServletRequest http) {
        limiter.check("map-ip", ClientIp.of(http), limits.mapPerIp(), limits.publicReadWindow());
        // Not counted, like the map: no search_log row, no impressions.
        return clusters.clusters(request, bounds, zoom);
    }

    @Operation(summary = "The public page of a published course (404 COURSE_NOT_FOUND for anything not public)")
    @GetMapping("/{courseId}/public")
    public PublicCourseResponse get(@PathVariable UUID courseId, HttpServletRequest http) {
        limiter.check("public-read-ip", ClientIp.of(http), limits.publicReadPerIp(), limits.publicReadWindow());
        PublicCourseResponse page = courses.get(courseId);
        try {
            tracking.pageView(courseId);
        } catch (RuntimeException e) {
            log.warn("Page view tracking failed: {}", e.getClass().getSimpleName());
        }
        return page;
    }
}
