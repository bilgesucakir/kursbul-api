package com.kursbul.api.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.config.OsmProperties;
import com.kursbul.api.dto.location.GeocodePrecision;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Reading a Nominatim answer and the "switched off" guard. No network: only parsing of a sample answer. */
class NominatimGeocodingClientTest {

    @Test
    void readsPointsLabelsPrecisionAndProvinceCode() {
        List<Map<String, Object>> body = List.of(
                Map.of("lat", "40.9912", "lon", "29.0312", "display_name", "5, Test Sokak, Moda, Kadikoy, Istanbul", "category", "place",
                        "type", "house", "addresstype", "house",
                        "address", Map.of("house_number", "5", "ISO3166-2-lvl4", "TR-34")),
                Map.of("lat", "40.99", "lon", "29.03", "display_name", "Test Sokak", "category", "highway", "type", "residential", "addresstype", "road"),
                Map.of("lat", "40.98", "lon", "29.02", "display_name", "Moda Mahallesi", "category", "boundary", "type", "administrative",
                        "addresstype", "suburb", "address", Map.of("ISO3166-2-lvl4", "TR-34")),
                Map.of("lat", "40.9", "lon", "29.1", "display_name", "Kadikoy", "category", "boundary", "type", "administrative", "addresstype", "town"),
                Map.of("lat", "not a number", "lon", "29.1", "display_name", "Broken"));

        List<GeocodingHit> hits = NominatimGeocodingClient.parse(body);

        assertThat(hits).hasSize(4);
        assertThat(hits.get(0).precision()).isEqualTo(GeocodePrecision.HOUSE);
        assertThat(hits.get(0).regionCode()).isEqualTo("TR-34");
        assertThat(hits.get(0).lat()).isEqualTo(40.9912);
        assertThat(hits.get(1).precision()).isEqualTo(GeocodePrecision.STREET);
        assertThat(hits.get(1).regionCode()).isNull();
        assertThat(hits.get(2).precision()).isEqualTo(GeocodePrecision.NEIGHBORHOOD);
        assertThat(hits.get(3).precision()).isEqualTo(GeocodePrecision.DISTRICT);
    }

    @Test
    void anEmptyOrMissingAnswerGivesNoHits() {
        assertThat(NominatimGeocodingClient.parse(null)).isEmpty();
        assertThat(NominatimGeocodingClient.parse(List.of())).isEmpty();
    }

    @Test
    void whenSwitchedOffItRefusesWithoutCallingOut() {
        OsmProperties off = new OsmProperties(false, "http://127.0.0.1:1", "http://127.0.0.1:1", Duration.ZERO, Duration.ZERO, Duration.ofSeconds(2),
                Duration.ofHours(24), Duration.ofDays(7), 10, 800);
        NominatimGeocodingClient client = new NominatimGeocodingClient(off);

        assertThatThrownBy(() -> client.search("anything")).isInstanceOf(OsmClientException.class);
    }
}
