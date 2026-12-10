package com.kursbul.api.dto.admin;

import com.kursbul.api.dto.location.TransitStopRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The body of the admin's transit stop replacement (doc 23 section 11): the whole new list of stops, each with the owner's rules
 * ({@link TransitStopRequest}); an empty list removes every stop. At most 30 stops (409 TRANSIT_STOP_LIMIT_REACHED).
 *
 * @param note required, 1 to 500 characters, no personal data: it goes to the activity log and to the provider team's history
 */
public record AdminTransitStopsRequest(@NotBlank @Size(max = 500) String note, @NotNull @Valid List<@NotNull @Valid TransitStopRequest> stops) {
}
