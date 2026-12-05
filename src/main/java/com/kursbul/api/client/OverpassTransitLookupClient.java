package com.kursbul.api.client;

import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Transit stops around a point through the OpenStreetMap Overpass API, called from our server only. One {@code around:}
 * query finds named stops (railway stations, halts and tram stops, subway stations, public transport stations and platforms,
 * bus stops, ferry terminals) and, in the same query, the route relations (bus, tram, subway, train, ferry lines) that have
 * one of those stops as a node member: their {@code ref} values become the line numbers. Stops that are only an area, or are not
 * a member of any route relation, come back without line numbers. Timeouts: connect 3 s, read 10 s (Overpass is slower than
 * Nominatim). Never used in tests (a stub replaces it, and the test profile switches it off).
 */
@Component
public class OverpassTransitLookupClient implements TransitLookupClient {

    private static final Logger log = LoggerFactory.getLogger(OverpassTransitLookupClient.class);

    private static final Set<String> ROUTES = Set.of("bus", "trolleybus", "tram", "subway", "light_rail", "train", "ferry");
    private static final int MAX_REFS = 10;
    private static final int MAX_REF_LENGTH = 20;

    private final OsmProperties props;
    private final RestClient rest;

    @Autowired
    public OverpassTransitLookupClient(OsmProperties props) {
        this(props, OsmHttp.client(props.overpassUrl(), Duration.ofSeconds(10)));
    }

    OverpassTransitLookupClient(OsmProperties props, RestClient rest) {
        this.props = props;
        this.rest = rest;
    }

    @Override
    public List<TransitCandidate> around(double lat, double lng, int radiusM) {
        if (!props.enabled()) {
            throw new OsmClientException("OpenStreetMap lookups are switched off.");
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("data", query(lat, lng, radiusM));
        Map<String, Object> body;
        try {
            body = rest.post().contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
                    .retrieve().body(new ParameterizedTypeReference<Map<String, Object>>() { });
        } catch (RestClientException e) {
            log.warn("Overpass call failed ({})", e.getClass().getSimpleName());
            throw new OsmClientException("The transit lookup failed.", e);
        }
        return parse(body);
    }

    static String query(double lat, double lng, int radiusM) {
        String around = String.format(Locale.ROOT, "(around:%d,%.6f,%.6f)", radiusM, lat, lng);
        return "[out:json][timeout:20];\n"
                + "(\n"
                + "  nwr" + around + "[name][railway~\"^(station|halt|tram_stop)$\"];\n"
                + "  nwr" + around + "[name][station=subway];\n"
                + "  nwr" + around + "[name][public_transport~\"^(station|platform)$\"];\n"
                + "  nwr" + around + "[name][highway=bus_stop];\n"
                + "  nwr" + around + "[name][amenity=ferry_terminal];\n"
                + ")->.stops;\n"
                + "node.stops->.n;\n"
                + "rel(bn.n)[route~\"^(bus|trolleybus|tram|subway|light_rail|train|ferry)$\"]->.r;\n"
                + ".stops out body center;\n"
                + ".r out body;\n";
    }

    /** Reads the Overpass JSON: stop elements become candidates, route relations give line numbers to their node members. */
    @SuppressWarnings("unchecked")
    static List<TransitCandidate> parse(Map<String, Object> body) {
        List<TransitCandidate> out = new ArrayList<>();
        if (body == null || !(body.get("elements") instanceof List<?> elements)) {
            return out;
        }
        Map<Long, Set<String>> refsByNode = new HashMap<>();
        for (Object e : elements) {
            if (e instanceof Map<?, ?> m && "relation".equals(m.get("type")) && m.get("tags") instanceof Map<?, ?> tags
                    && tags.get("route") instanceof String route && ROUTES.contains(route) && tags.get("ref") instanceof String ref
                    && !ref.isBlank() && m.get("members") instanceof List<?> members) {
                for (Object member : members) {
                    if (member instanceof Map<?, ?> mm && "node".equals(mm.get("type")) && mm.get("ref") instanceof Number id) {
                        refsByNode.computeIfAbsent(id.longValue(), k -> new LinkedHashSet<>()).add(ref.strip());
                    }
                }
            }
        }
        for (Object e : elements) {
            if (!(e instanceof Map<?, ?> m) || !(m.get("tags") instanceof Map<?, ?> rawTags) || rawTags.get("route") != null
                    || !(m.get("type") instanceof String type) || !(m.get("id") instanceof Number id)) {
                continue;
            }
            Map<String, Object> tags = (Map<String, Object>) rawTags;
            String name = tags.get("name") instanceof String s ? s.strip() : "";
            if (name.isEmpty()) {
                continue;
            }
            if (name.length() > 150) {
                name = name.substring(0, 150);
            }
            Double lat = m.get("lat") instanceof Number n ? n.doubleValue() : null;
            Double lng = m.get("lon") instanceof Number n ? n.doubleValue() : null;
            if ((lat == null || lng == null) && m.get("center") instanceof Map<?, ?> c) {
                lat = c.get("lat") instanceof Number n ? n.doubleValue() : null;
                lng = c.get("lon") instanceof Number n ? n.doubleValue() : null;
            }
            if (lat == null || lng == null) {
                continue;
            }
            List<String> refs = "node".equals(type) ? refsFor(refsByNode.get(id.longValue())) : List.of();
            out.add(new TransitCandidate(name, mode(tags), lat, lng, refs, wheelchair(tags), type + "/" + id.longValue()));
        }
        return out;
    }

    private static List<String> refsFor(Set<String> refs) {
        if (refs == null) {
            return List.of();
        }
        return refs.stream().filter(r -> r.length() <= MAX_REF_LENGTH).limit(MAX_REFS).toList();
    }

    /** Mode from the tags: specific railway and ferry tags first, then the mode flags of public transport stops. */
    static TransitMode mode(Map<String, Object> tags) {
        if ("tram_stop".equals(tags.get("railway"))) {
            return TransitMode.TRAM;
        }
        if ("subway".equals(tags.get("station")) || "light_rail".equals(tags.get("station")) || yes(tags, "subway") || yes(tags, "light_rail")) {
            return TransitMode.METRO;
        }
        if ("bus_stop".equals(tags.get("highway")) || yes(tags, "bus") || yes(tags, "trolleybus")) {
            return TransitMode.BUS;
        }
        if ("ferry_terminal".equals(tags.get("amenity")) || yes(tags, "ferry")) {
            return TransitMode.FERRY;
        }
        if (yes(tags, "tram")) {
            return TransitMode.TRAM;
        }
        if ("station".equals(tags.get("railway")) || "halt".equals(tags.get("railway")) || yes(tags, "train")) {
            return TransitMode.TRAIN;
        }
        return TransitMode.OTHER;
    }

    /** {@code wheelchair=yes} is YES, {@code no} is NO; limited, designated or nothing is UNKNOWN. */
    static WheelchairAccess wheelchair(Map<String, Object> tags) {
        Object w = tags.get("wheelchair");
        if ("yes".equals(w)) {
            return WheelchairAccess.YES;
        }
        if ("no".equals(w)) {
            return WheelchairAccess.NO;
        }
        return WheelchairAccess.UNKNOWN;
    }

    private static boolean yes(Map<String, Object> tags, String key) {
        return "yes".equals(tags.get(key));
    }
}
