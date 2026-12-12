package com.kursbul.api.dto.location;

import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.TransitSource;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * A transit stop the provider keeps: typed in (source MANUAL, the default) or taken over by the client from map data
 * (web: OpenFreeMap tiles, iOS: MapKit; source OSM, {@code lineRefs} may be empty). GTFS is refused (400 INVALID_TRANSIT_SOURCE). The server sets
 * {@code confirmedByProvider = true} (and {@code refreshedAt} for OSM): the provider sending this is the confirmation.
 */
public record TransitStopRequest(
        @NotBlank @Size(max = 150) String stopName,
        @NotNull TransitMode mode,
        @Size(max = 10) List<@NotBlank @Size(max = 20) String> lineRefs,
        @Min(0) @Max(100_000) Integer distanceM,
        WheelchairAccess wheelchair,
        TransitSource source) {
}
