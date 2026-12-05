package com.kursbul.api.dto.search;

import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.util.List;

/** A saved transit stop near a venue that shows its exact address. Every saved stop is confirmed by the provider (doc 18). */
public record PublicTransitStopResponse(String stopName, TransitMode mode, List<String> lineRefs, Integer distanceM, WheelchairAccess wheelchair) {
}
