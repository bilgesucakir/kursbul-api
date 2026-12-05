package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.client.GeocodingHit;
import com.kursbul.api.dto.location.GeocodePrecision;
import com.kursbul.api.support.FakeGeocodingClient;
import com.kursbul.api.support.ProviderTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The app-wide Nominatim throttle (one request a second) and the per-account limit. The interval is set to an hour here, so a
 * second lookup cannot get a slot within the maximum wait and is answered 503 GEOCODER_BUSY; a repeated query is a cache hit
 * and needs no slot. The per-account limit is lowered to 3 an hour.
 */
@TestPropertySource(properties = {"kursbul.osm.nominatim-min-interval=1h", "kursbul.rate-limit.geocode-per-account-per-hour=3"})
class GeocodingThrottleTest extends ProviderTestBase {

    @Autowired
    private FakeGeocodingClient nominatim;

    @Test
    void aSecondLookupInTheSameSecondIsBusyAndTheAccountLimitCounts() throws Exception {
        nominatim.reset();
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = Integer.parseInt(jdbc.queryForObject("select d.id::text from district d join city c on c.id = d.city_id where c.plate_code = 34 "
                + "and d.centroid is not null order by d.id limit 1", String.class));
        double lat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, district);
        double lng = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, district);
        nominatim.hits = new ArrayList<>(List.of(new GeocodingHit(lat, lng, "x", GeocodePrecision.HOUSE, "TR-34")));
        String url = "/api/v1/providers/" + providerId + "/locations/geocode";
        String body1 = "{\"addressLine\":\"Throttle Bir " + System.nanoTime() + "\",\"neighborhoodId\":" + anyNeighborhoodIn(district) + "}";
        String body2 = "{\"addressLine\":\"Throttle Iki " + System.nanoTime() + "\",\"neighborhoodId\":" + anyNeighborhoodIn(district) + "}";

        MvcResult first = postAs(owner, url, body1);
        assertThat(first.getResponse().getStatus()).isEqualTo(200);
        MvcResult busy = postAs(owner, url, body2);
        assertThat(busy.getResponse().getStatus()).isEqualTo(503);
        assertThat(read(busy.getResponse().getContentAsString(), "$.code")).isEqualTo("GEOCODER_BUSY");
        assertThat(nominatim.queries).hasSize(1);

        // The first query again: from the cache, no slot needed. This is the third request of the account: allowed; the fourth is not.
        assertThat(postAs(owner, url, body1).getResponse().getStatus()).isEqualTo(200);
        assertThat(nominatim.queries).hasSize(1);
        MvcResult limited = postAs(owner, url, body1);
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(limited.getResponse().getContentAsString(), "$.code")).isEqualTo("TOO_MANY_REQUESTS");
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
    }
}
