package com.kursbul.api.client;

import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.dto.location.GeocodePrecision;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Address search through the OpenStreetMap Nominatim API ({@code /search}), called from our server only. Country Turkey,
 * Turkish names, five results, address details for the province check. Timeouts: connect 3 s, read 5 s. Never used in
 * tests (a stub replaces it, and the test profile switches it off). The throttle, the cache and the per-account limit live
 * in the service, not here.
 */
@Component
public class NominatimGeocodingClient implements GeocodingClient {

    private static final Logger log = LoggerFactory.getLogger(NominatimGeocodingClient.class);

    private static final Set<String> HOUSE_TYPES = Set.of("house", "building", "amenity", "shop", "office", "tourism", "leisure",
            "man_made", "craft", "historic", "healthcare", "club", "emergency");
    private static final Set<String> STREET_TYPES = Set.of("road", "street", "pedestrian", "footway", "path", "cycleway",
            "residential", "highway", "square");
    private static final Set<String> NEIGHBORHOOD_TYPES = Set.of("neighbourhood", "neighborhood", "suburb", "quarter", "hamlet",
            "village", "city_block", "isolated_dwelling", "borough", "locality");

    private final OsmProperties props;
    private final RestClient rest;

    @Autowired
    public NominatimGeocodingClient(OsmProperties props) {
        this(props, OsmHttp.client(props.nominatimUrl(), Duration.ofSeconds(5)));
    }

    NominatimGeocodingClient(OsmProperties props, RestClient rest) {
        this.props = props;
        this.rest = rest;
    }

    @Override
    public List<GeocodingHit> search(String query) {
        if (!props.enabled()) {
            throw new OsmClientException("OpenStreetMap lookups are switched off.");
        }
        List<Map<String, Object>> body;
        try {
            body = rest.get()
                    .uri(b -> b.path("/search")
                            .queryParam("q", "{q}")
                            .queryParam("countrycodes", "tr")
                            .queryParam("format", "jsonv2")
                            .queryParam("addressdetails", "1")
                            .queryParam("limit", "5")
                            .queryParam("accept-language", "tr")
                            .build(query))
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() { });
        } catch (RestClientException e) {
            log.warn("Nominatim call failed ({})", e.getClass().getSimpleName());
            throw new OsmClientException("The address search failed.", e);
        }
        return parse(body);
    }

    /** Turns the Nominatim {@code jsonv2} array into hits; entries without a usable point are skipped. */
    static List<GeocodingHit> parse(List<Map<String, Object>> body) {
        List<GeocodingHit> out = new ArrayList<>();
        if (body == null) {
            return out;
        }
        for (Map<String, Object> item : body) {
            Double lat = number(item.get("lat"));
            Double lng = number(item.get("lon"));
            if (lat == null || lng == null || !Double.isFinite(lat) || !Double.isFinite(lng)) {
                continue;
            }
            Map<String, Object> address = item.get("address") instanceof Map<?, ?> m ? castMap(m) : Map.of();
            String label = item.get("display_name") instanceof String s ? s.strip() : "";
            if (label.length() > 300) {
                label = label.substring(0, 300);
            }
            String region = address.get("ISO3166-2-lvl4") instanceof String s && !s.isBlank() ? s.strip() : null;
            out.add(new GeocodingHit(lat, lng, label, precision(item, address), region));
        }
        return out;
    }

    /** House or a named place = HOUSE; a road = STREET; a mahalle or suburb = NEIGHBORHOOD; anything bigger = DISTRICT. */
    static GeocodePrecision precision(Map<String, Object> item, Map<String, Object> address) {
        String addressType = lower(item.get("addresstype"));
        String category = lower(item.get("category"));
        String type = lower(item.get("type"));
        if (address.containsKey("house_number") || HOUSE_TYPES.contains(addressType) || "building".equals(category)) {
            return GeocodePrecision.HOUSE;
        }
        if (STREET_TYPES.contains(addressType) || "highway".equals(category)) {
            return GeocodePrecision.STREET;
        }
        if (NEIGHBORHOOD_TYPES.contains(addressType) || (addressType.isEmpty() && NEIGHBORHOOD_TYPES.contains(type))) {
            return GeocodePrecision.NEIGHBORHOOD;
        }
        return GeocodePrecision.DISTRICT;
    }

    private static String lower(Object o) {
        return o instanceof String s ? s.toLowerCase(Locale.ROOT) : "";
    }

    private static Double number(Object o) {
        if (o instanceof Number n) {
            return n.doubleValue();
        }
        if (o instanceof String s) {
            try {
                return Double.parseDouble(s.strip());
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }
}
