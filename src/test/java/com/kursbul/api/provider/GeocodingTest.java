package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.client.GeocodingHit;
import com.kursbul.api.dto.location.GeocodePrecision;
import com.kursbul.api.support.FakeGeocodingClient;
import com.kursbul.api.support.ProviderTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Address to pin suggestions (doc 15, "Geocoding"). Nominatim is replaced by a stub: no test reaches the network. Covers the
 * happy path, the province check, the cache, the errors and the guards. The throttle and the per-account limit have their own
 * classes (they need their own settings).
 */
class GeocodingTest extends ProviderTestBase {

    @Autowired
    private FakeGeocodingClient nominatim;

    private int district;
    private int neighborhood;
    private double centreLat;
    private double centreLng;
    private String plate;

    @BeforeEach
    void fixture() {
        nominatim.reset();
        district = Integer.parseInt(jdbc.queryForObject("select d.id::text from district d join city c on c.id = d.city_id where c.plate_code = 34 "
                + "and d.centroid is not null order by d.id limit 1", String.class));
        neighborhood = anyNeighborhoodIn(district);
        centreLat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, district);
        centreLng = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, district);
        plate = "TR-34";
    }

    private String url(String providerId) {
        return "/api/v1/providers/" + providerId + "/locations/geocode";
    }

    private String body(String address) {
        return "{\"addressLine\":\"" + address + "\",\"neighborhoodId\":" + neighborhood + "}";
    }

    private GeocodingHit hit(double lat, double lng, String label, GeocodePrecision precision, String region) {
        return new GeocodingHit(lat, lng, label, precision, region);
    }

    @Test
    void returnsCandidatesInsideTheProvinceAndSavesNothing() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int before = jdbc.queryForObject("select count(*) from location", Integer.class);
        nominatim.hits = new ArrayList<>(List.of(
                hit(centreLat + 0.01, centreLng + 0.01, "Test Sokak 5, Istanbul", GeocodePrecision.HOUSE, plate),
                hit(centreLat + 0.02, centreLng, "Test Sokak, Istanbul", GeocodePrecision.STREET, plate)));

        MvcResult r = postAs(owner, url(providerId), body("Test Sokak 5"));
        String json = r.getResponse().getContentAsString();

        assertThat(r.getResponse().getStatus()).as(json).isEqualTo(200);
        assertThat(read(json, "$.attribution")).isEqualTo("© OpenStreetMap contributors");
        assertThat(com.jayway.jsonpath.JsonPath.<List<Object>>read(json, "$.candidates")).hasSize(2);
        assertThat(read(json, "$.candidates[0].label")).isEqualTo("Test Sokak 5, Istanbul");
        assertThat(read(json, "$.candidates[0].precision")).isEqualTo("HOUSE");
        assertThat(com.jayway.jsonpath.JsonPath.<Number>read(json, "$.candidates[0].lat").doubleValue()).isEqualTo(centreLat + 0.01, org.assertj.core.api.Assertions.within(1e-6));
        assertThat(read(json, "$.candidates[1].precision")).isEqualTo("STREET");
        // Only address text and place names went out; nothing was saved.
        assertThat(nominatim.queries).hasSize(1);
        assertThat(nominatim.queries.get(0)).startsWith("Test Sokak 5, ").contains("Mahallesi")
                .contains(jdbc.queryForObject("select name from district where id = ?", String.class, district))
                .endsWith(jdbc.queryForObject("select name from city where plate_code = 34", String.class));
        assertThat(nominatim.queries.get(0)).doesNotContain(owner.email()).doesNotContain(owner.accountId()).doesNotContain(providerId);
        assertThat(jdbc.queryForObject("select count(*) from location", Integer.class)).isEqualTo(before);
    }

    @Test
    void candidatesOutsideTheChosenProvinceAreDropped() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        nominatim.hits = new ArrayList<>(List.of(
                hit(centreLat + 0.01, centreLng, "Right city", GeocodePrecision.HOUSE, plate),
                // Another province code, even though the point is close: dropped by the province code.
                hit(centreLat + 0.01, centreLng + 0.01, "Wrong province code", GeocodePrecision.HOUSE, "TR-06"),
                // No province code, but 300 km away (Ankara): dropped by the distance to the district centre.
                hit(39.93, 32.86, "Far away", GeocodePrecision.HOUSE, null),
                // No province code, close to the centre: kept (the distance check is enough).
                hit(centreLat, centreLng + 0.02, "Close, no code", GeocodePrecision.STREET, null),
                // Right code but 100 km from the district centre: dropped by the distance.
                hit(centreLat + 0.9, centreLng, "Same code, too far", GeocodePrecision.DISTRICT, plate),
                // Outside Turkey.
                hit(48.85, 2.35, "Paris", GeocodePrecision.HOUSE, plate)));

        String json = postAs(owner, url(providerId), body("Any Sokak " + System.nanoTime())).getResponse().getContentAsString();

        assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(json, "$.candidates[*].label")).containsExactly("Right city", "Close, no code");
    }

    @Test
    void atMostFiveCandidatesAndDuplicatePointsAreMerged() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        List<GeocodingHit> many = new ArrayList<>();
        many.add(hit(centreLat, centreLng, "Same point", GeocodePrecision.HOUSE, plate));
        many.add(hit(centreLat, centreLng, "Same point again", GeocodePrecision.HOUSE, plate));
        for (int i = 1; i <= 8; i++) {
            many.add(hit(centreLat + i * 0.001, centreLng, "Point " + i, GeocodePrecision.STREET, plate));
        }
        nominatim.hits = many;

        String json = postAs(owner, url(providerId), body("Many Sokak " + System.nanoTime())).getResponse().getContentAsString();

        List<String> labels = com.jayway.jsonpath.JsonPath.read(json, "$.candidates[*].label");
        assertThat(labels).hasSize(5).first().isEqualTo("Same point");
        assertThat(labels).doesNotContain("Same point again");
    }

    @Test
    void theSameQueryIsAnsweredFromTheCache() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        nominatim.hits = new ArrayList<>(List.of(hit(centreLat, centreLng, "Cached", GeocodePrecision.HOUSE, plate)));
        String address = "Onbir Sokak " + System.nanoTime();

        postAs(owner, url(providerId), body(address));
        MvcResult again = postAs(owner, url(providerId), body("  " + address.toUpperCase() + "  "));

        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat(nominatim.queries).hasSize(1);
    }

    @Test
    void anUnavailableGeocoderIs502WithoutUpstreamText() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        nominatim.fail = true;

        MvcResult r = postAs(owner, url(providerId), body("Down Sokak " + System.nanoTime()));

        assertThat(r.getResponse().getStatus()).isEqualTo(502);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("GEOCODER_UNAVAILABLE");
        assertThat(r.getResponse().getContentAsString()).doesNotContain("stub is down");
    }

    @Test
    void validationAndGuards() throws Exception {
        Login owner = manager();
        Login staff = manager();
        Login stranger = manager();
        Login user = plainUser();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String otherProvider = read(createProvider(stranger, "CLUB"), "$.id");
        addMember(providerId, staff.accountId(), "STAFF");
        nominatim.hits = new ArrayList<>(List.of(hit(centreLat, centreLng, "x", GeocodePrecision.HOUSE, plate)));

        assertThat(postAs(owner, url(providerId), "{\"addressLine\":\"  \",\"neighborhoodId\":" + neighborhood + "}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(owner, url(providerId), "{\"neighborhoodId\":" + neighborhood + "}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(owner, url(providerId), "{\"addressLine\":\"A\"}").getResponse().getStatus()).isEqualTo(400);
        assertThat(postAs(owner, url(providerId), "{\"addressLine\":\"" + "a".repeat(301) + "\",\"neighborhoodId\":" + neighborhood + "}").getResponse().getStatus()).isEqualTo(400);
        MvcResult unknown = postAs(owner, url(providerId), "{\"addressLine\":\"A\",\"neighborhoodId\":2147483000}");
        assertThat(unknown.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(unknown.getResponse().getContentAsString(), "$.code")).isEqualTo("UNKNOWN_NEIGHBORHOOD");
        assertThat(nominatim.queries).isEmpty();

        MvcResult asStaff = postAs(staff, url(providerId), body("Staff Sokak"));
        assertThat(asStaff.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(asStaff.getResponse().getContentAsString(), "$.code")).isEqualTo("OWNER_ONLY");
        assertThat(postAs(stranger, url(providerId), body("Intruder Sokak")).getResponse().getStatus()).isEqualTo(403);
        assertThat(postAs(user, url(providerId), body("User Sokak")).getResponse().getStatus()).isEqualTo(403);
        assertThat(postAs(owner, url(otherProvider), body("Foreign Sokak")).getResponse().getStatus()).isEqualTo(403);
        assertThat(nominatim.queries).isEmpty();
        assertThat(mvc.perform(postJson(url(providerId), body("No login"))).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
