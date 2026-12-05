package com.kursbul.api.dto.location;

import java.util.List;

/** Up to 5 suggestions inside the chosen province, best match first. {@code attribution} must be shown with them. */
public record GeocodeResponse(List<GeocodeCandidate> candidates, String attribution) {
}
