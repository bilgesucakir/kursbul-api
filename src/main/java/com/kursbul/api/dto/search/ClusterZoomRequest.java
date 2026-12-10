package com.kursbul.api.dto.search;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * The zoom of {@code GET /api/v1/courses/map/clusters} (doc 18): the web map zoom level, 0 to 22. One grid cell is
 * {@code 80 / 2^zoom} degrees wide and high (the service uses at most zoom 16).
 */
public record ClusterZoomRequest(@NotNull @Min(0) @Max(22) Integer zoom) {
}
