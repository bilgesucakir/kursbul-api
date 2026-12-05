package com.kursbul.api.dto.location;

import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.util.List;

/**
 * A nearby stop found in OpenStreetMap. The provider keeps it by sending these values to the add-transit-stop route
 * ({@code source} OSM). {@code alreadyAdded} is true when the location already has a saved stop with this name and mode.
 */
public record TransitSuggestion(String name, TransitMode mode, int distanceM, List<String> lineRefs, WheelchairAccess wheelchair,
                                String osmRef, boolean alreadyAdded) {
}
