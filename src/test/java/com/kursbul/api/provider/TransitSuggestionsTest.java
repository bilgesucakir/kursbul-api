package com.kursbul.api.provider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.client.TransitCandidate;
import com.kursbul.api.entity.location.enums.TransitMode;
import com.kursbul.api.entity.location.enums.WheelchairAccess;
import com.kursbul.api.support.FakeTransitLookupClient;
import com.kursbul.api.support.ProviderTestBase;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Transit stop suggestions from OpenStreetMap (doc 15, "Transit stops"). Overpass is replaced by a stub: no test reaches the
 * network. Each test has its own venue pin near 40.99 N, 29.03 E; 0.001 degree of latitude is about 111 m.
 */
class TransitSuggestionsTest extends ProviderTestBase {

    private static final java.util.concurrent.atomic.AtomicInteger PINS = new java.util.concurrent.atomic.AtomicInteger();

    /** The pin of the venue of the running test: every test gets its own, because answers are cached per pin. */
    private double lat;
    private double lng;

    @Autowired
    private FakeTransitLookupClient overpass;

    @BeforeEach
    void reset() {
        overpass.reset();
        int n = PINS.incrementAndGet();
        lat = 40.99 + n * 0.0001;
        lng = 29.03 + n * 0.0002;
    }

    /** A venue with a real pin at this test's point, in the first Istanbul district. */
    private String pin(Login owner, String providerId) throws Exception {
        MvcResult r = postAs(owner, "/api/v1/providers/" + providerId + "/locations",
                locationBody(districtId(34, 0), lat, lng, true, ALL_ANSWERS, null));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return read(r.getResponse().getContentAsString(), "$.id");
    }

    private TransitCandidate stop(String name, TransitMode mode, double dLat, List<String> refs, WheelchairAccess w, String ref) {
        return new TransitCandidate(name, mode, lat + dLat, lng, refs, w, ref);
    }

    private String suggestionsUrl(String providerId, String locationId) {
        return "/api/v1/providers/" + providerId + "/locations/" + locationId + "/transit-stops/suggestions";
    }

    private MvcResult getAs(Login who, String url) throws Exception {
        return mvc.perform(authed(get(url), who.token())).andReturn();
    }

    @Test
    void suggestionsAreGroupedSortedByDistanceAndCutToTheRadius() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        overpass.candidates = new ArrayList<>(List.of(
                stop("Kadıköy İskelesi", TransitMode.FERRY, 0.004, List.of("15", "9"), WheelchairAccess.UNKNOWN, "node/2"),
                stop("kadikoy iskelesi", TransitMode.FERRY, 0.003, List.of("K1"), WheelchairAccess.YES, "node/1"),
                stop("Kadıköy İskelesi", TransitMode.BUS, 0.005, List.of(), WheelchairAccess.NO, "node/3"),
                stop("M4 Metro", TransitMode.METRO, 0.001, List.of("M4"), WheelchairAccess.YES, "way/4"),
                stop("Uzak Durağı", TransitMode.BUS, 0.02, List.of("500T"), WheelchairAccess.UNKNOWN, "node/5")));

        MvcResult r = getAs(owner, suggestionsUrl(providerId, locationId));
        String json = r.getResponse().getContentAsString();

        assertThat(r.getResponse().getStatus()).as(json).isEqualTo(200);
        assertThat(read(json, "$.attribution")).isEqualTo("© OpenStreetMap contributors");
        assertThat(read(json, "$.radiusM")).isEqualTo("800");
        // Nearest first; one entry per named stop and mode; the far stop (2.2 km) is cut.
        assertThat(JsonPath.<List<String>>read(json, "$.suggestions[*].name")).containsExactly("M4 Metro", "kadikoy iskelesi", "Kadıköy İskelesi");
        assertThat(JsonPath.<List<String>>read(json, "$.suggestions[*].mode")).containsExactly("METRO", "FERRY", "BUS");
        assertThat(JsonPath.<Integer>read(json, "$.suggestions[0].distanceM")).isBetween(105, 118);
        assertThat(JsonPath.<Integer>read(json, "$.suggestions[1].distanceM")).isBetween(325, 340);
        assertThat(read(json, "$.suggestions[0].wheelchair")).isEqualTo("YES");
        assertThat(read(json, "$.suggestions[0].osmRef")).isEqualTo("way/4");
        // The ferry stop keeps the nearest part's id and takes the line numbers of both parts, in number order.
        assertThat(read(json, "$.suggestions[1].osmRef")).isEqualTo("node/1");
        assertThat(JsonPath.<List<String>>read(json, "$.suggestions[1].lineRefs")).containsExactly("9", "15", "K1");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.suggestions[*].alreadyAdded")).containsOnly(false);
        // Nothing is saved by asking.
        assertThat(jdbc.queryForObject("select count(*) from location_transit_stop where location_id = ?::uuid", Integer.class, locationId)).isZero();
    }

    @Test
    void stopsAlreadySavedAreMarkedAndTakingOneOverStoresItAsConfirmedOsm() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        overpass.candidates = new ArrayList<>(List.of(
                stop("M4 Metro", TransitMode.METRO, 0.001, List.of("M4"), WheelchairAccess.YES, "node/4"),
                stop("Iskele", TransitMode.FERRY, 0.003, List.of(), WheelchairAccess.UNKNOWN, "node/5")));

        // The provider ticks the metro stop: the existing add route with the suggestion's data and source OSM.
        MvcResult added = postAs(owner, "/api/v1/providers/" + providerId + "/locations/" + locationId + "/transit-stops",
                "{\"stopName\":\"M4 Metro\",\"mode\":\"METRO\",\"lineRefs\":[\"M4\"],\"distanceM\":111,\"wheelchair\":\"YES\",\"source\":\"OSM\"}");
        assertThat(added.getResponse().getStatus()).as(added.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(read(added.getResponse().getContentAsString(), "$.source")).isEqualTo("OSM");
        assertThat(read(added.getResponse().getContentAsString(), "$.confirmedByProvider")).isEqualTo("true");
        String stopId = read(added.getResponse().getContentAsString(), "$.id");
        assertThat(jdbc.queryForObject("select confirmed_by_provider and refreshed_at is not null and source = 'OSM' from location_transit_stop where id = ?::uuid",
                Boolean.class, stopId)).isTrue();

        // A hand-typed stop has no refresh time.
        String manual = read(postAs(owner, "/api/v1/providers/" + providerId + "/locations/" + locationId + "/transit-stops",
                "{\"stopName\":\"Elle\",\"mode\":\"BUS\"}").getResponse().getContentAsString(), "$.id");
        assertThat(jdbc.queryForObject("select refreshed_at is null and source = 'MANUAL' from location_transit_stop where id = ?::uuid", Boolean.class, manual)).isTrue();

        String json = getAs(owner, suggestionsUrl(providerId, locationId)).getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(json, "$.suggestions[*].name")).containsExactly("M4 Metro", "Iskele");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.suggestions[*].alreadyAdded")).containsExactly(true, false);
        // The same name with another mode is another stop.
        assertThat(jdbc.queryForObject("select count(*) from location_transit_stop where location_id = ?::uuid", Integer.class, locationId)).isEqualTo(2);
    }

    @Test
    void atMostTwentySuggestionsAreReturned() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        List<TransitCandidate> many = new ArrayList<>();
        for (int i = 1; i <= 30; i++) {
            many.add(stop("Durak " + String.format("%02d", i), TransitMode.BUS, i * 0.0002, List.of(), WheelchairAccess.UNKNOWN, "node/" + i));
        }
        overpass.candidates = many;

        String json = getAs(owner, suggestionsUrl(providerId, locationId)).getResponse().getContentAsString();

        List<String> names = JsonPath.read(json, "$.suggestions[*].name");
        assertThat(names).hasSize(20);
        assertThat(names.get(0)).isEqualTo("Durak 01");
        assertThat(names.get(19)).isEqualTo("Durak 20");
    }

    @Test
    void aVenueWithoutAPinOfItsOwnIs409AndNothingIsAsked() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        int district = districtId(34, 0);
        String body = "{\"districtId\":" + district + ",\"neighborhoodId\":" + anyNeighborhoodIn(district) + ",\"primary\":false,\"accessibility\":" + ALL_ANSWERS + "}";
        MvcResult created = postAs(owner, "/api/v1/providers/" + providerId + "/locations", body);
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        String locationId = read(created.getResponse().getContentAsString(), "$.id");

        MvcResult r = getAs(owner, suggestionsUrl(providerId, locationId));

        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("COORDINATES_REQUIRED");
        assertThat(overpass.calls).isEmpty();
    }

    @Test
    void theSamePinIsAnsweredFromTheCache() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        overpass.candidates = new ArrayList<>(List.of(stop("Bir", TransitMode.BUS, 0.001, List.of(), WheelchairAccess.UNKNOWN, "node/1")));

        assertThat(getAs(owner, suggestionsUrl(providerId, locationId)).getResponse().getStatus()).isEqualTo(200);
        assertThat(getAs(owner, suggestionsUrl(providerId, locationId)).getResponse().getStatus()).isEqualTo(200);

        assertThat(overpass.calls).hasSize(1);
        assertThat(overpass.calls.get(0)[2]).isEqualTo(800.0);
    }

    @Test
    void anUnavailableLookupIs502WithoutUpstreamText() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        overpass.fail = true;

        MvcResult r = getAs(owner, suggestionsUrl(providerId, locationId));

        assertThat(r.getResponse().getStatus()).isEqualTo(502);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("TRANSIT_LOOKUP_UNAVAILABLE");
        assertThat(r.getResponse().getContentAsString()).doesNotContain("stub is down");
    }

    @Test
    void guardsStaffOutsidersAndForeignLocations() throws Exception {
        Login owner = manager();
        Login staff = manager();
        Login stranger = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);
        String otherProvider = read(createProvider(stranger, "CLUB"), "$.id");
        String otherLocation = read(createLocation(stranger, otherProvider, true), "$.id");
        addMember(providerId, staff.accountId(), "STAFF");

        MvcResult asStaff = getAs(staff, suggestionsUrl(providerId, locationId));
        assertThat(asStaff.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(asStaff.getResponse().getContentAsString(), "$.code")).isEqualTo("OWNER_ONLY");
        assertThat(getAs(stranger, suggestionsUrl(providerId, locationId)).getResponse().getStatus()).isEqualTo(403);
        assertThat(getAs(owner, suggestionsUrl(providerId, otherLocation)).getResponse().getStatus()).isEqualTo(404);
        assertThat(getAs(owner, suggestionsUrl(providerId, java.util.UUID.randomUUID().toString())).getResponse().getStatus()).isEqualTo(404);
        assertThat(overpass.calls).isEmpty();
    }

    @Test
    void theClientCannotSendGtfsAsTheSource() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = pin(owner, providerId);

        MvcResult r = postAs(owner, "/api/v1/providers/" + providerId + "/locations/" + locationId + "/transit-stops",
                "{\"stopName\":\"x\",\"mode\":\"BUS\",\"source\":\"GTFS\"}");

        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_TRANSIT_SOURCE");
    }
}
