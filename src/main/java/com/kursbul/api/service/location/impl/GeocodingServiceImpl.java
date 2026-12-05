package com.kursbul.api.service.location.impl;

import com.kursbul.api.client.GeocodingClient;
import com.kursbul.api.client.GeocodingHit;
import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.dto.location.GeocodeCandidate;
import com.kursbul.api.dto.location.GeocodeRequest;
import com.kursbul.api.dto.location.GeocodeResponse;
import com.kursbul.api.entity.reference.DistrictEntity;
import com.kursbul.api.entity.reference.NeighborhoodEntity;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.reference.NeighborhoodRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.location.GeocodingService;
import com.kursbul.api.service.provider.support.ProviderAccess;
import com.kursbul.api.util.RequestThrottle;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.TtlCache;
import com.kursbul.api.util.location.GeoMath;
import com.kursbul.api.util.location.LocationRules;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Address to pin suggestions (docs 15). Order of work: access, input, per-account limit, cache, app-wide throttle, Nominatim.
 * The query is the typed address plus the mahalle, ilce and il names; only that text leaves the server. Candidates are kept
 * when they are inside the chosen province: the province code OpenStreetMap reports must be the one of the chosen city
 * (plate code, {@code TR-34}), and the point must be within {@link LocationRules#MAX_PIN_DISTANCE_M} of the district centre
 * (skipped when the district has none; a candidate that can be checked by neither is dropped). Nothing is saved. Not
 * transactional on purpose: no database connection is held while we wait for the outside service.
 */
@Service
public class GeocodingServiceImpl implements GeocodingService {

    private static final Logger log = LoggerFactory.getLogger(GeocodingServiceImpl.class);
    private static final int MAX_CANDIDATES = 5;

    private final GeocodingClient client;
    private final NeighborhoodRepository neighborhoods;
    private final ProviderAccess access;
    private final RateLimiter limiter;
    private final RateLimitProperties limits;
    private final RequestThrottle throttle;
    private final TtlCache<String, List<GeocodingHit>> cache;

    public GeocodingServiceImpl(GeocodingClient client, NeighborhoodRepository neighborhoods, ProviderAccess access,
                                RateLimiter limiter, RateLimitProperties limits, OsmProperties osm, Clock clock) {
        this.client = client;
        this.neighborhoods = neighborhoods;
        this.access = access;
        this.limiter = limiter;
        this.limits = limits;
        this.throttle = new RequestThrottle(osm.nominatimMinInterval(), osm.maxWait());
        this.cache = new TtlCache<>(osm.cacheMaxEntries(), osm.geocodeCacheTtl(), clock);
    }

    @Override
    public GeocodeResponse geocode(UUID providerId, GeocodeRequest req) {
        access.requireOwnerOrAdmin(providerId);
        access.load(providerId);
        NeighborhoodEntity n = neighborhoods.findWithPlace(req.neighborhoodId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_NEIGHBORHOOD", "The neighbourhood does not exist."));
        DistrictEntity d = n.getDistrict();
        String query = req.addressLine().strip() + ", " + n.getName() + " Mahallesi, " + d.getName() + ", " + d.getCity().getName();
        limiter.check("geocode-account", Caller.accountId().toString(), limits.geocodePerAccountPerHour(), Duration.ofHours(1));

        String key = Text.fold(query).replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        List<GeocodingHit> hits = cache.get(key).orElse(null);
        if (hits == null) {
            if (!throttle.acquire()) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "GEOCODER_BUSY", "The address search is busy. Try again in a moment.", 3L);
            }
            try {
                hits = List.copyOf(client.search(query));
            } catch (RuntimeException e) {
                log.warn("Geocoding failed for provider {} ({})", providerId, e.getClass().getSimpleName());
                throw new ApiException(HttpStatus.BAD_GATEWAY, "GEOCODER_UNAVAILABLE", "The address search is not available now. Place the pin by hand.");
            }
            cache.put(key, hits);
        }

        String region = String.format(Locale.ROOT, "TR-%02d", d.getCity().getPlateCode());
        Double centreLat = d.getCentroid() == null ? null : d.getCentroid().getY();
        Double centreLng = d.getCentroid() == null ? null : d.getCentroid().getX();
        List<GeocodeCandidate> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (GeocodingHit h : hits) {
            if (!insideProvince(h, region, centreLat, centreLng)) {
                continue;
            }
            if (!seen.add(String.format(Locale.ROOT, "%.5f,%.5f", h.lat(), h.lng()))) {
                continue;
            }
            out.add(new GeocodeCandidate(round6(h.lat()), round6(h.lng()), h.label(), h.precision()));
            if (out.size() == MAX_CANDIDATES) {
                break;
            }
        }
        log.info("Geocode for provider {}: {} found, {} kept", providerId, hits.size(), out.size());
        return new GeocodeResponse(out, LocationRules.OSM_ATTRIBUTION);
    }

    private static boolean insideProvince(GeocodingHit h, String region, Double centreLat, Double centreLng) {
        if (!Double.isFinite(h.lat()) || !Double.isFinite(h.lng()) || h.lat() < LocationServiceImpl.MIN_LAT || h.lat() > LocationServiceImpl.MAX_LAT
                || h.lng() < LocationServiceImpl.MIN_LON || h.lng() > LocationServiceImpl.MAX_LON) {
            return false;
        }
        if (h.regionCode() != null && !h.regionCode().equalsIgnoreCase(region)) {
            return false;
        }
        if (centreLat != null && centreLng != null) {
            return GeoMath.distanceM(h.lat(), h.lng(), centreLat, centreLng) <= LocationRules.MAX_PIN_DISTANCE_M;
        }
        return h.regionCode() != null;
    }

    private static double round6(double v) {
        return Math.round(v * 1_000_000d) / 1_000_000d;
    }
}
