package com.kursbul.api.service.location.impl;

import com.kursbul.api.client.TransitCandidate;
import com.kursbul.api.client.TransitLookupClient;
import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.location.TransitSuggestion;
import com.kursbul.api.dto.location.TransitSuggestionsResponse;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.location.LocationRepository;
import com.kursbul.api.repository.location.LocationTransitStopRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.location.TransitSuggestionService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.RequestThrottle;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.TtlCache;
import com.kursbul.api.util.location.GeoMath;
import com.kursbul.api.util.location.LocationRules;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Nearby transit stops of a venue from OpenStreetMap (docs 15). Order of work: access, the venue (404 when it is not this
 * provider's), the pin must be a real one (409 COORDINATES_REQUIRED), per-account limit, cache (per pin, 7 days), app-wide
 * throttle (one request in 2 s), Overpass. The raw stops are then cut to the radius, grouped (one named stop of one mode
 * appears once, the nearest, with the line numbers of all its parts), sorted by distance and cut to 20. Nothing is saved.
 * Not transactional on purpose: no database connection is held while we wait for the outside service.
 */
@Service
public class TransitSuggestionServiceImpl implements TransitSuggestionService {

    private static final Logger log = LoggerFactory.getLogger(TransitSuggestionServiceImpl.class);
    static final int MAX_SUGGESTIONS = 20;
    private static final int MAX_REFS = 10;
    private static final int MAX_REF_LENGTH = 20;

    private final TransitLookupClient client;
    private final LocationRepository locations;
    private final LocationTransitStopRepository stops;
    private final ProviderAccess access;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;
    private final RequestThrottle throttle;
    private final TtlCache<String, List<TransitCandidate>> cache;
    private final int radiusM;

    public TransitSuggestionServiceImpl(TransitLookupClient client, LocationRepository locations, LocationTransitStopRepository stops,
                                        ProviderAccess access, RateLimiter limiter, RateLimitProperties limits, OsmProperties osm, Clock clock) {
        this.client = client;
        this.locations = locations;
        this.stops = stops;
        this.access = access;
        this.limiter = limiter;
        this.limits = limits;
        this.throttle = new RequestThrottle(osm.overpassMinInterval(), osm.maxWait());
        this.cache = new TtlCache<>(osm.cacheMaxEntries(), osm.transitCacheTtl(), clock);
        this.radiusM = osm.transitRadiusM();
    }

    @Override
    public TransitSuggestionsResponse suggest(UUID providerId, UUID locationId) {
        access.requireOwnerOrAdmin(providerId);
        LocationEntity l = locations.findOfProvider(locationId, providerId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "LOCATION_NOT_FOUND", "Location not found."));
        if (!Boolean.TRUE.equals(l.getHasCoordinates())) {
            throw new ApiException(HttpStatus.CONFLICT, "COORDINATES_REQUIRED",
                    "Place the pin of this location first: suggestions need a real point, not the district centre.");
        }
        double lat = l.getGeo().getY();
        double lng = l.getGeo().getX();
        limiter.check("transit-suggestions-account", Caller.accountId().toString(), limits.transitSuggestionsPerAccountPerHour(), Duration.ofHours(1));

        String key = String.format(Locale.ROOT, "%.5f,%.5f,%d", lat, lng, radiusM);
        List<TransitCandidate> found = cache.get(key).orElse(null);
        if (found == null) {
            if (!throttle.acquire()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "TRANSIT_LOOKUP_BUSY", "The stop search is busy. Try again in a moment.", 5L);
            }
            try {
                found = List.copyOf(client.around(lat, lng, radiusM));
            } catch (RuntimeException e) {
                log.warn("Transit lookup failed for location {} ({})", locationId, e.getClass().getSimpleName());
                throw new ApiException(HttpStatus.BAD_GATEWAY, "TRANSIT_LOOKUP_UNAVAILABLE", "The stop search is not available now. Add stops by hand.");
            }
            cache.put(key, found);
        }

        Set<String> saved = new HashSet<>();
        stops.findByLocation_IdInOrderByCreatedAtAsc(List.of(locationId))
                .forEach(s -> saved.add(groupKey(s.getStopName(), s.getMode())));

        List<TransitSuggestion> out = group(found, lat, lng, radiusM, saved);
        log.info("Transit suggestions for location {}: {} found, {} suggested", locationId, found.size(), out.size());
        return new TransitSuggestionsResponse(radiusM, out, LocationRules.OSM_ATTRIBUTION);
    }

    /** Cuts to the radius, groups by (name, mode) keeping the nearest, sorts by distance and cuts to the maximum. */
    static List<TransitSuggestion> group(List<TransitCandidate> found, double lat, double lng, int radiusM, Set<String> saved) {
        record Agg(String name, TransitMode mode, double distance, WheelchairAccess wheelchair, String osmRef, Set<String> refs) {
        }
        Map<String, Agg> best = new LinkedHashMap<>();
        for (TransitCandidate c : found) {
            double d = GeoMath.distanceM(lat, lng, c.lat(), c.lng());
            if (!(d <= radiusM)) {
                continue;
            }
            String key = groupKey(c.name(), c.mode());
            Agg old = best.get(key);
            Set<String> refs = new LinkedHashSet<>(old == null ? Set.of() : old.refs());
            if (c.lineRefs() != null) {
                refs.addAll(c.lineRefs());
            }
            if (old == null || d < old.distance()) {
                WheelchairAccess w = c.wheelchair() == null ? WheelchairAccess.UNKNOWN : c.wheelchair();
                if (w == WheelchairAccess.UNKNOWN && old != null) {
                    w = old.wheelchair();
                }
                best.put(key, new Agg(c.name(), c.mode(), d, w, c.osmRef(), refs));
            } else {
                best.put(key, new Agg(old.name(), old.mode(), old.distance(),
                        old.wheelchair() == WheelchairAccess.UNKNOWN && c.wheelchair() != null ? c.wheelchair() : old.wheelchair(), old.osmRef(), refs));
            }
        }
        List<Agg> sorted = new ArrayList<>(best.values());
        sorted.sort(Comparator.comparingDouble(Agg::distance).thenComparing(Agg::name));
        List<TransitSuggestion> out = new ArrayList<>();
        for (Agg a : sorted) {
            List<String> refs = a.refs().stream().map(String::strip).filter(r -> !r.isEmpty() && r.length() <= MAX_REF_LENGTH)
                    .sorted(Comparator.comparing(TransitSuggestionServiceImpl::refOrder).thenComparing(r -> r)).limit(MAX_REFS).toList();
            out.add(new TransitSuggestion(a.name(), a.mode(), (int) Math.round(a.distance()), refs, a.wheelchair(), a.osmRef(),
                    saved.contains(groupKey(a.name(), a.mode()))));
            if (out.size() == MAX_SUGGESTIONS) {
                break;
            }
        }
        return out;
    }

    /** Numeric line numbers sort by number ("9" before "10"), the rest after them. */
    private static long refOrder(String ref) {
        StringBuilder digits = new StringBuilder();
        for (char ch : ref.toCharArray()) {
            if (!Character.isDigit(ch) || digits.length() >= 9) {
                break;
            }
            digits.append(ch);
        }
        return digits.isEmpty() ? Long.MAX_VALUE : Long.parseLong(digits.toString());
    }

    /** One named stop of one mode: names compare without case, accents and extra spaces. */
    static String groupKey(String name, TransitMode mode) {
        return Text.fold(name == null ? "" : name).replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT) + "|" + mode;
    }
}
