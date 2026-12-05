package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Reading an Overpass answer (stops, modes, wheelchair, line numbers from route relations) and the query text. No network. */
class OverpassTransitLookupClientTest {

    @Test
    void readsStopsModesWheelchairAndLineRefsFromRouteRelations() {
        Map<String, Object> body = Map.of("elements", List.of(
                Map.of("type", "node", "id", 1, "lat", 40.99, "lon", 29.03,
                        "tags", Map.of("name", "Kozyatagi", "railway", "station", "station", "subway", "wheelchair", "yes")),
                Map.of("type", "node", "id", 2, "lat", 40.991, "lon", 29.031,
                        "tags", Map.of("name", "Okul Duragi", "highway", "bus_stop", "wheelchair", "limited")),
                Map.of("type", "way", "id", 3, "center", Map.of("lat", 40.992, "lon", 29.032),
                        "tags", Map.of("name", "Iskele", "amenity", "ferry_terminal")),
                Map.of("type", "node", "id", 4, "lat", 40.993, "lon", 29.033, "tags", Map.of("railway", "tram_stop")),
                Map.of("type", "node", "id", 5, "lat", 40.994, "lon", 29.034, "tags", Map.of("name", "Tramvay", "railway", "tram_stop", "wheelchair", "no")),
                Map.of("type", "relation", "id", 100, "tags", Map.of("type", "route", "route", "bus", "ref", "500T"),
                        "members", List.of(Map.of("type", "node", "ref", 2, "role", "platform"), Map.of("type", "way", "ref", 3, "role", ""))),
                Map.of("type", "relation", "id", 101, "tags", Map.of("type", "route", "route", "bus", "ref", "15"),
                        "members", List.of(Map.of("type", "node", "ref", 2, "role", "platform")))));

        List<TransitCandidate> out = OverpassTransitLookupClient.parse(body);

        assertThat(out).extracting(TransitCandidate::name).containsExactly("Kozyatagi", "Okul Duragi", "Iskele", "Tramvay");
        assertThat(out.get(0).mode()).isEqualTo(TransitMode.METRO);
        assertThat(out.get(0).wheelchair()).isEqualTo(WheelchairAccess.YES);
        assertThat(out.get(0).osmRef()).isEqualTo("node/1");
        assertThat(out.get(1).mode()).isEqualTo(TransitMode.BUS);
        assertThat(out.get(1).wheelchair()).isEqualTo(WheelchairAccess.UNKNOWN);
        assertThat(out.get(1).lineRefs()).containsExactlyInAnyOrder("500T", "15");
        assertThat(out.get(2).mode()).isEqualTo(TransitMode.FERRY);
        assertThat(out.get(2).lat()).isEqualTo(40.992);
        assertThat(out.get(2).osmRef()).isEqualTo("way/3");
        assertThat(out.get(2).lineRefs()).isEmpty();
        assertThat(out.get(3).mode()).isEqualTo(TransitMode.TRAM);
        assertThat(out.get(3).wheelchair()).isEqualTo(WheelchairAccess.NO);
    }

    @Test
    void modeFromTagsOfPublicTransportPlatforms() {
        assertThat(OverpassTransitLookupClient.mode(Map.of("public_transport", "platform", "bus", "yes"))).isEqualTo(TransitMode.BUS);
        assertThat(OverpassTransitLookupClient.mode(Map.of("public_transport", "station", "ferry", "yes"))).isEqualTo(TransitMode.FERRY);
        assertThat(OverpassTransitLookupClient.mode(Map.of("railway", "halt"))).isEqualTo(TransitMode.TRAIN);
        assertThat(OverpassTransitLookupClient.mode(Map.of("public_transport", "platform"))).isEqualTo(TransitMode.OTHER);
    }

    @Test
    void theQueryAsksForTheStopKindsAndTheRouteRelationsAroundThePoint() {
        String q = OverpassTransitLookupClient.query(40.99, 29.03, 800);

        assertThat(q).contains("around:800,40.990000,29.030000").contains("tram_stop").contains("station=subway").contains("bus_stop")
                .contains("ferry_terminal").contains("rel(bn.n)").contains("[out:json]");
    }

    @Test
    void whenSwitchedOffItRefusesWithoutCallingOut() {
        OsmProperties off = new OsmProperties(false, "http://127.0.0.1:1", "http://127.0.0.1:1", Duration.ZERO, Duration.ZERO, Duration.ofSeconds(2),
                Duration.ofHours(24), Duration.ofDays(7), 10, 800);
        OverpassTransitLookupClient client = new OverpassTransitLookupClient(off);

        assertThatThrownBy(() -> client.around(40.99, 29.03, 800)).isInstanceOf(OsmClientException.class);
    }
}
