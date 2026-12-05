package com.kursbul.api.client;

import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.util.List;

/** One transit stop found around a point: raw, not yet grouped or sorted. {@code osmRef} looks like {@code node/123}. */
public record TransitCandidate(String name, TransitMode mode, double lat, double lng, List<String> lineRefs,
                               WheelchairAccess wheelchair, String osmRef) {
}
