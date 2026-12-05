package com.kursbul.api.controller.location;

import com.kursbul.api.dto.location.GeocodeRequest;
import com.kursbul.api.dto.location.GeocodeResponse;
import com.kursbul.api.dto.location.LocationRequest;
import com.kursbul.api.dto.location.LocationResponse;
import com.kursbul.api.dto.location.TransitStopRequest;
import com.kursbul.api.dto.location.TransitStopResponse;
import com.kursbul.api.dto.location.TransitSuggestionsResponse;
import com.kursbul.api.service.location.GeocodingService;
import com.kursbul.api.service.location.LocationService;
import com.kursbul.api.service.location.TransitSuggestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Locations of a provider and their transit stops (doc 15). Members read, owners change. */
@Tag(name = "Provider locations", description = "Venues with accessibility answers and nearby transit stops")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/locations", produces = MediaType.APPLICATION_JSON_VALUE)
public class LocationController {

    private static final String MEMBER = "@access.isProviderMember(#providerId) or @access.isAdmin()";

    private final LocationService locations;
    private final GeocodingService geocoding;
    private final TransitSuggestionService suggestions;

    public LocationController(LocationService locations, GeocodingService geocoding, TransitSuggestionService suggestions) {
        this.locations = locations;
        this.geocoding = geocoding;
        this.suggestions = suggestions;
    }

    @Operation(summary = "List the locations of a provider")
    @GetMapping
    @PreAuthorize(MEMBER)
    public List<LocationResponse> list(@PathVariable UUID providerId) {
        return locations.list(providerId);
    }

    @Operation(summary = "Add a location (owner); every accessibility question must be answered")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public LocationResponse create(@PathVariable UUID providerId, @Valid @RequestBody LocationRequest request) {
        return locations.create(providerId, request);
    }

    @Operation(summary = "Suggest pins for an address (owner); nothing is saved. Source: OpenStreetMap Nominatim")
    @PostMapping(path = "/geocode", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public GeocodeResponse geocode(@PathVariable UUID providerId, @Valid @RequestBody GeocodeRequest request) {
        return geocoding.geocode(providerId, request);
    }

    @Operation(summary = "Get a location")
    @GetMapping("/{locationId}")
    @PreAuthorize(MEMBER)
    public LocationResponse get(@PathVariable UUID providerId, @PathVariable UUID locationId) {
        return locations.get(providerId, locationId);
    }

    @Operation(summary = "Update a location: full replace (owner)")
    @PutMapping(path = "/{locationId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public LocationResponse update(@PathVariable UUID providerId, @PathVariable UUID locationId,
                                   @Valid @RequestBody LocationRequest request) {
        return locations.update(providerId, locationId, request);
    }

    @Operation(summary = "Delete a location (owner)")
    @DeleteMapping("/{locationId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID locationId) {
        locations.delete(providerId, locationId);
    }

    @Operation(summary = "List the transit stops of a location")
    @GetMapping("/{locationId}/transit-stops")
    @PreAuthorize(MEMBER)
    public List<TransitStopResponse> listStops(@PathVariable UUID providerId, @PathVariable UUID locationId) {
        return locations.listStops(providerId, locationId);
    }

    @Operation(summary = "Suggest nearby transit stops of a location (owner); nothing is saved. Source: OpenStreetMap Overpass")
    @GetMapping("/{locationId}/transit-stops/suggestions")
    @PreAuthorize(MEMBER)
    public TransitSuggestionsResponse suggestStops(@PathVariable UUID providerId, @PathVariable UUID locationId) {
        return suggestions.suggest(providerId, locationId);
    }

    @Operation(summary = "Add a transit stop: typed in, or taken over from a suggestion (owner)")
    @PostMapping(path = "/{locationId}/transit-stops", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.CREATED)
    public TransitStopResponse addStop(@PathVariable UUID providerId, @PathVariable UUID locationId,
                                       @Valid @RequestBody TransitStopRequest request) {
        return locations.addStop(providerId, locationId, request);
    }

    @Operation(summary = "Delete a transit stop (owner)")
    @DeleteMapping("/{locationId}/transit-stops/{stopId}")
    @PreAuthorize(MEMBER)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteStop(@PathVariable UUID providerId, @PathVariable UUID locationId, @PathVariable UUID stopId) {
        locations.deleteStop(providerId, locationId, stopId);
    }
}
