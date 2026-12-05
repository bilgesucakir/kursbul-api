package com.kursbul.api.dto.location;

import java.util.List;

/** Stops around a venue, nearest first, one entry per named stop and mode. {@code attribution} must be shown with them. */
public record TransitSuggestionsResponse(int radiusM, List<TransitSuggestion> suggestions, String attribution) {
}
