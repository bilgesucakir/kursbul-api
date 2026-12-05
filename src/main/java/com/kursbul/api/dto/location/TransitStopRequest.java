package com.kursbul.api.dto.location;

import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/** A transit stop typed in by the provider (source MANUAL). Suggestions from OSM / GTFS come later. */
public record TransitStopRequest(
        @NotBlank @Size(max = 150) String stopName,
        @NotNull TransitMode mode,
        @Size(max = 10) List<@NotBlank @Size(max = 20) String> lineRefs,
        @Min(0) @Max(100_000) Integer distanceM,
        WheelchairAccess wheelchair) {
}
