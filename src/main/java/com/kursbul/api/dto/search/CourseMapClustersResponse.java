package com.kursbul.api.dto.search;

import java.util.List;

/**
 * The answer of {@code GET /api/v1/courses/map/clusters} (doc 18): counts and coordinates only, no course, venue or provider data.
 *
 * @param clusters     at most 500 by default (`kursbul.map.max-clusters`), largest {@code courseCount} first
 * @param clusterCount number of clusters in this answer
 * @param courseCount  sum of the cluster course counts of this answer
 * @param venueCount   sum of the cluster venue counts of this answer
 * @param truncated    true when more clusters existed than the cap (the smallest were dropped)
 */
public record CourseMapClustersResponse(List<Cluster> clusters, int clusterCount, int courseCount, int venueCount, boolean truncated) {

    /**
     * One grid cell: {@code lat} / {@code lng} are the average of the distinct venue points in the cell, the min / max values are the bounds
     * of those points (the client can zoom to them). {@code courseCount} is the number of distinct courses, {@code venueCount} the number of
     * distinct venue points.
     */
    public record Cluster(double lat, double lng, int courseCount, int venueCount, double minLat, double minLng, double maxLat, double maxLng) {
    }
}
