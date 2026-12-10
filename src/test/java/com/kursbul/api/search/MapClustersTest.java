package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Map clusters (doc 18 "Map clusters"): grouping at two zoom levels, the shared filters, what is left out (hidden address, no coordinates,
 * draft, online, hidden provider), the area forms (none, a box of any size, a place, a point), validation and public access.
 * Every request carries {@code q=<tag>} (shared database).
 * <p>Points (zoom 8 cells are 0.3125 degrees: lat 40.9375 to 41.25, lng 28.75 to 29.0625 and 29.0625 to 29.375; zoom 5 cells are 2.5):
 * venue A1 (41.00, 28.90) with two courses, venue A2 (41.10, 28.95) with one course (same cell as A1 at zoom 8), venue B (41.00, 29.20)
 * with one course (next cell), and a venue in Ankara with one course (another cell at every zoom up to 5).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MapClustersTest extends SearchTestBase {

    private static final String TAG = newTag();
    private static final double A1_LAT = 41.00;
    private static final double A1_LNG = 28.90;
    private static final double A2_LAT = 41.10;
    private static final double A2_LNG = 28.95;
    private static final double B_LAT = 41.00;
    private static final double B_LNG = 29.20;

    private int istanbul;
    private int cityId;
    private int ankaraDistrict;
    private double ankaraLat;
    private double ankaraLng;
    private String hiddenCourse;
    private String noCoordsCourse;
    private String onlineCourse;
    private String draftCourse;
    private boolean built;

    @BeforeEach
    void fixture() throws Exception {
        if (built) {
            return;
        }
        built = true;
        istanbul = districtId(34, 0);
        cityId = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, istanbul);
        ankaraDistrict = districtId(6, 0);
        ankaraLat = centreLat(ankaraDistrict);
        ankaraLng = centreLng(ankaraDistrict);

        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", TAG + " Kume Kulubu");
        String a1 = venueShown(owner, provider, istanbul, A1_LAT, A1_LNG, true, true, "ADDR-A1-" + TAG, "HALL-A1-" + TAG);
        String a2 = venueShown(owner, provider, istanbul, A2_LAT, A2_LNG, true, "ADDR-A2-" + TAG, "HALL-A2-" + TAG);
        String b = venueShown(owner, provider, istanbul, B_LAT, B_LNG, true, "ADDR-B-" + TAG, "HALL-B-" + TAG);
        String ankara = venueShown(owner, provider, ankaraDistrict, ankaraLat, ankaraLng, true, "ADDR-ANK-" + TAG, "HALL-ANK-" + TAG);
        String hidden = venueShown(owner, provider, istanbul, 41.02, 28.91, false, "ADDR-H-" + TAG, "HALL-H-" + TAG);
        String noCoords = noCoordinatesVenue(owner, provider);

        publish(owner, provider, venueCourse("SPORTS", TAG + " A1 Spor", a1, null));
        publish(owner, provider, venueCourse("MUSIC", TAG + " A1 Piyano", a1, 1000));
        publish(owner, provider, venueCourse("SPORTS", TAG + " A2 Spor", a2, null));
        publish(owner, provider, venueCourse("SPORTS", TAG + " B Spor", b, null));
        publish(owner, provider, venueCourse("SPORTS", TAG + " Ankara Spor", ankara, null));
        hiddenCourse = publish(owner, provider, venueCourse("SPORTS", TAG + " Gizli", hidden, null));
        noCoordsCourse = publish(owner, provider, venueCourse("SPORTS", TAG + " Koordinatsiz", noCoords, null));
        onlineCourse = publish(owner, provider, courseBody("ART", TAG + " Cevrimici"));
        draftCourse = draft(owner, provider, venueCourse("SPORTS", TAG + " Taslak", a1, null));
    }

    private String noCoordinatesVenue(Login owner, String provider) throws Exception {
        // An old row from before V22: shows its address but has no pin of its own (see MapTest).
        String body = "{\"showExactAddress\":false,\"addressLine\":\"ADDR-NC-" + TAG + "\",\"districtId\":" + istanbul + ",\"neighborhoodId\":"
                + anyNeighborhoodIn(istanbul) + ",\"primary\":false,\"accessibility\":" + ALL_ANSWERS + "}";
        MvcResult r = postAs(owner, "/api/v1/providers/" + provider + "/locations", body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(r.getResponse().getContentAsString(), "$.id");
        jdbc.update("update location set show_exact_address = true where id = ?::uuid", id);
        return id;
    }

    private Map<String, Object> venueCourse(String type, String name, String venueId, Integer monthlyPrice) {
        Map<String, Object> m = courseBody(type, name);
        m.put("locationMode", "VENUE");
        m.put("locationId", venueId);
        if (monthlyPrice != null) {
            m.put("free", false);
            m.put("priceAmount", monthlyPrice);
            m.put("billingPeriod", "MONTHLY");
        }
        return m;
    }

    private String clusters(String query) throws Exception {
        return publicOk("/api/v1/courses/map/clusters?q=" + TAG + "&" + query);
    }

    private void clusterError(String query, String code) throws Exception {
        MvcResult r = publicGet("/api/v1/courses/map/clusters?q=" + TAG + "&" + query);
        assertThat(r.getResponse().getStatus()).as(query + " " + r.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).as(query).isEqualTo(code);
    }

    private static int count(String body, String path) {
        return JsonPath.<Integer>read(body, path);
    }

    // ---------------------------------------------------------------- grouping

    @Test
    void venuePointsAreGroupedIntoCellsAtZoom8() throws Exception {
        // Istanbul only (the place filter), so the numbers do not depend on the Ankara pin.
        String body = clusters("zoom=8&cityId=" + cityId);
        assertThat(count(body, "$.clusterCount")).isEqualTo(2);
        assertThat(count(body, "$.courseCount")).isEqualTo(4);
        assertThat(count(body, "$.venueCount")).isEqualTo(3);
        assertThat(JsonPath.<Boolean>read(body, "$.truncated")).isFalse();
        // Largest first: the cell of A1 and A2 (3 courses, 2 venue points), then B.
        assertThat(count(body, "$.clusters[0].courseCount")).isEqualTo(3);
        assertThat(count(body, "$.clusters[0].venueCount")).isEqualTo(2);
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].lat").doubleValue()).isCloseTo((A1_LAT + A2_LAT) / 2, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].lng").doubleValue()).isCloseTo((A1_LNG + A2_LNG) / 2, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].minLat").doubleValue()).isCloseTo(A1_LAT, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].minLng").doubleValue()).isCloseTo(A1_LNG, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].maxLat").doubleValue()).isCloseTo(A2_LAT, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[0].maxLng").doubleValue()).isCloseTo(A2_LNG, within(1e-9));
        assertThat(count(body, "$.clusters[1].courseCount")).isEqualTo(1);
        assertThat(count(body, "$.clusters[1].venueCount")).isEqualTo(1);
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].lat").doubleValue()).isCloseTo(B_LAT, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].lng").doubleValue()).isCloseTo(B_LNG, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].minLat").doubleValue()).isCloseTo(B_LAT, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].maxLng").doubleValue()).isCloseTo(B_LNG, within(1e-9));
    }

    @Test
    void aSmallerZoomMergesCellsAndALargerOneSplitsThem() throws Exception {
        // Zoom 5 (2.5 degree cells): all of Istanbul is one cell with 4 courses and 3 venue points.
        String wide = clusters("zoom=5&cityId=" + cityId);
        assertThat(count(wide, "$.clusterCount")).isEqualTo(1);
        assertThat(count(wide, "$.clusters[0].courseCount")).isEqualTo(4);
        assertThat(count(wide, "$.clusters[0].venueCount")).isEqualTo(3);
        assertThat(JsonPath.<Number>read(wide, "$.clusters[0].lat").doubleValue()).isCloseTo((A1_LAT + A2_LAT + B_LAT) / 3, within(1e-9));
        assertThat(JsonPath.<Number>read(wide, "$.clusters[0].minLng").doubleValue()).isCloseTo(A1_LNG, within(1e-9));
        assertThat(JsonPath.<Number>read(wide, "$.clusters[0].maxLng").doubleValue()).isCloseTo(B_LNG, within(1e-9));
        // Zoom 0: one cell for everything. Zoom 16: every venue point is its own cluster (cells of about 0.0012 degrees).
        assertThat(count(clusters("zoom=0&cityId=" + cityId), "$.clusterCount")).isEqualTo(1);
        String fine = clusters("zoom=16&cityId=" + cityId);
        assertThat(count(fine, "$.clusterCount")).isEqualTo(3);
        assertThat(count(fine, "$.courseCount")).isEqualTo(4);
        assertThat(count(fine, "$.clusters[0].courseCount")).isEqualTo(2);
        // Zooms above 16 are used as 16.
        assertThat(clusters("zoom=22&cityId=" + cityId)).isEqualTo(fine);
        assertThat(clusters("zoom=17&cityId=" + cityId)).isEqualTo(fine);
    }

    @Test
    void theAnswerHoldsCountsAndCoordinatesOnly() throws Exception {
        String body = clusters("zoom=8");
        assertThat(JsonPath.<Map<String, Object>>read(body, "$").keySet())
                .containsExactlyInAnyOrder("clusters", "clusterCount", "courseCount", "venueCount", "truncated");
        assertThat(JsonPath.<Map<String, Object>>read(body, "$.clusters[0]").keySet())
                .containsExactlyInAnyOrder("lat", "lng", "courseCount", "venueCount", "minLat", "minLng", "maxLat", "maxLng");
        assertThat(body).doesNotContain("ADDR-").doesNotContain("HALL-").doesNotContain(TAG).doesNotContain(hiddenCourse)
                .doesNotContain(noCoordsCourse).doesNotContain(onlineCourse).doesNotContain(draftCourse);
    }

    @Test
    void theTopLevelCountsAreSumsOverTheClusters() throws Exception {
        String body = clusters("zoom=8");
        assertThat(count(body, "$.courseCount")).isEqualTo(JsonPath.<List<Integer>>read(body, "$.clusters[*].courseCount").stream().mapToInt(i -> i).sum());
        assertThat(count(body, "$.venueCount")).isEqualTo(JsonPath.<List<Integer>>read(body, "$.clusters[*].venueCount").stream().mapToInt(i -> i).sum());
        assertThat(count(body, "$.clusterCount")).isEqualTo(JsonPath.<List<Object>>read(body, "$.clusters").size());
    }

    // ---------------------------------------------------------------- what is left out

    @Test
    void hiddenAddressNoCoordinatesDraftAndOnlineCoursesAreNotCounted() throws Exception {
        // 4 Istanbul courses + 1 Ankara course; the hidden venue, the venue without a pin, the draft and the online course add nothing.
        String body = clusters("zoom=0");
        assertThat(count(body, "$.courseCount")).isEqualTo(5);
        assertThat(count(body, "$.venueCount")).isEqualTo(4);
        assertThat(count(body, "$.clusterCount")).isEqualTo(1);
        // The hidden pin (41.02, 28.91) lies inside the bounds of the A cell, so a leak would change the bounds or the averages at zoom 16.
        String fine = clusters("zoom=16");
        assertThat(count(fine, "$.clusterCount")).isEqualTo(4);
        assertThat(count(fine, "$.venueCount")).isEqualTo(4);
        assertThat(JsonPath.<List<Number>>read(fine, "$.clusters[*].lat")).noneMatch(v -> Math.abs(v.doubleValue() - 41.02) < 1e-9);
        // Online courses stay out even when asked for.
        assertThat(count(clusters("zoom=0&includeOnline=true"), "$.courseCount")).isEqualTo(5);
    }

    @Test
    void unpublishedCoursesAndCoursesOfAnInactiveProviderLeaveTheClusters() throws Exception {
        String tag = newTag();
        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", tag + " Gecici Kulup");
        String venue = venueShown(owner, provider, istanbul, 41.02, 28.95, true, true, "ADDR-G-" + tag, "HALL-G-" + tag);
        String course = publish(owner, provider, venueCourse("SPORTS", tag + " Gecici Kurs", venue, null));
        String url = "/api/v1/courses/map/clusters?zoom=8&q=" + tag;
        assertThat(count(publicOk(url), "$.courseCount")).isEqualTo(1);
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", owner.accountId());
        assertThat(count(publicOk(url), "$.clusterCount")).isZero();
        jdbc.update("update account set status = 'ACTIVE' where id = ?::uuid", owner.accountId());
        assertThat(count(publicOk(url), "$.courseCount")).isEqualTo(1);
        courseAction(owner, provider, course, "unpublish", 200);
        assertThat(count(publicOk(url), "$.clusterCount")).isZero();
    }

    @Test
    void anAnswerWithoutPinsIsAnEmptyList() throws Exception {
        String body = publicOk("/api/v1/courses/map/clusters?q=" + newTag() + "&zoom=8");
        assertThat(count(body, "$.clusterCount")).isZero();
        assertThat(JsonPath.<List<Object>>read(body, "$.clusters")).isEmpty();
        assertThat(count(body, "$.courseCount")).isZero();
        assertThat(JsonPath.<Boolean>read(body, "$.truncated")).isFalse();
    }

    // ---------------------------------------------------------------- the filters are the map's

    @Test
    void theFiltersAreTheSameAsTheMapAndTheSearch() throws Exception {
        String place = "&cityId=" + cityId;
        // MUSIC: only the piano course of A1, so the A cell has 1 course and 1 venue point.
        String music = clusters("zoom=8&types=MUSIC" + place);
        assertThat(count(music, "$.clusterCount")).isEqualTo(1);
        assertThat(count(music, "$.courseCount")).isEqualTo(1);
        assertThat(JsonPath.<Number>read(music, "$.clusters[0].lat").doubleValue()).isCloseTo(A1_LAT, within(1e-9));
        // Price filters use the same price as the search.
        assertThat(count(clusters("zoom=8&minPrice=500" + place), "$.courseCount")).isEqualTo(1);
        assertThat(count(clusters("zoom=8&free=true" + place), "$.courseCount")).isEqualTo(3);
        assertThat(count(clusters("zoom=8&maxPrice=500" + place), "$.courseCount")).isEqualTo(3);
        // Text is folded like the search.
        String text = publicOk("/api/v1/courses/map/clusters?zoom=8&q=" + TAG + " A1 PİYANO");
        assertThat(count(text, "$.courseCount")).isEqualTo(1);
        // Ignored: sort, page, size.
        assertThat(clusters("zoom=8&sort=PRICE&page=3&size=1" + place)).isEqualTo(clusters("zoom=8" + place));
        clusterError("zoom=8&minPrice=10&maxPrice=5", "INVALID_RANGE");
        clusterError("zoom=8&online=true", "ONLINE_NOT_ON_MAP");
        clusterError("zoom=8&deliveryModes=ONLINE", "ONLINE_NOT_ON_MAP");
    }

    // ---------------------------------------------------------------- the areas

    @Test
    void withoutAnAreaTheWholeCountryIsUsed() throws Exception {
        String body = clusters("zoom=5");
        assertThat(count(body, "$.clusterCount")).isEqualTo(2);
        assertThat(count(body, "$.courseCount")).isEqualTo(5);
        assertThat(count(body, "$.clusters[0].courseCount")).isEqualTo(4);
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].lat").doubleValue()).isCloseTo(ankaraLat, within(1e-9));
        assertThat(JsonPath.<Number>read(body, "$.clusters[1].lng").doubleValue()).isCloseTo(ankaraLng, within(1e-9));
    }

    @Test
    void aBoundingBoxOfAnySizeIsAllowed() throws Exception {
        // Far larger than the 1.5 x 2.0 degrees of the map: the whole of Turkey.
        String turkey = clusters("zoom=5&minLat=35.8&minLng=25.5&maxLat=42.2&maxLng=45");
        assertThat(count(turkey, "$.courseCount")).isEqualTo(5);
        assertThat(status("/api/v1/courses/map?q=" + TAG + "&minLat=35.8&minLng=25.5&maxLat=42.2&maxLng=45")).isEqualTo(400);
        // A box around Istanbul leaves Ankara out; a small box around A1 only has A1.
        assertThat(count(clusters("zoom=5&minLat=40&minLng=28&maxLat=42&maxLng=30"), "$.courseCount")).isEqualTo(4);
        String a1 = clusters("zoom=8&minLat=40.99&minLng=28.89&maxLat=41.01&maxLng=28.91");
        assertThat(count(a1, "$.courseCount")).isEqualTo(2);
        assertThat(count(a1, "$.venueCount")).isEqualTo(1);
        // A box with nothing inside.
        assertThat(count(clusters("zoom=8&minLat=36&minLng=26&maxLat=36.5&maxLng=26.5"), "$.clusterCount")).isZero();
    }

    @Test
    void aPlaceAndAPointRestrictTheClusters() throws Exception {
        assertThat(count(clusters("zoom=5&cityId=" + cityId), "$.courseCount")).isEqualTo(4);
        assertThat(count(clusters("zoom=5&districtId=" + ankaraDistrict), "$.courseCount")).isEqualTo(1);
        // Within 5 km of A1 only A1 (A2 is about 11 km away).
        String near = clusters("zoom=8&lat=" + A1_LAT + "&lng=" + A1_LNG + "&radiusKm=5");
        assertThat(count(near, "$.courseCount")).isEqualTo(2);
        assertThat(count(near, "$.venueCount")).isEqualTo(1);
    }

    @Test
    void areaFormsAreValidated() throws Exception {
        clusterError("zoom=8&cityId=" + cityId + "&minLat=40&minLng=28&maxLat=42&maxLng=30", "AREA_AMBIGUOUS");
        clusterError("zoom=8&cityId=" + cityId + "&lat=41&lng=29", "AREA_AMBIGUOUS");
        clusterError("zoom=8&lat=41&lng=29&minLat=40&minLng=28&maxLat=42&maxLng=30", "AREA_AMBIGUOUS");
        clusterError("zoom=8&minLat=40&maxLat=42", "BOUNDS_INCOMPLETE");
        clusterError("zoom=8&minLat=42&minLng=28&maxLat=40&maxLng=30", "INVALID_RANGE");
        clusterError("zoom=8&minLat=40&minLng=30&maxLat=42&maxLng=30", "INVALID_RANGE");
        clusterError("zoom=8&minLat=95&minLng=28&maxLat=96&maxLng=30", "VALIDATION_FAILED");
        clusterError("zoom=8&lat=41", "LOCATION_INCOMPLETE");
        clusterError("zoom=8&lat=41&lng=29&radiusKm=51", "VALIDATION_FAILED");
    }

    @Test
    void theZoomIsRequiredAndBetween0And22() throws Exception {
        clusterError("cityId=" + cityId, "VALIDATION_FAILED");
        clusterError("zoom=-1", "VALIDATION_FAILED");
        clusterError("zoom=23", "VALIDATION_FAILED");
        assertThat(status("/api/v1/courses/map/clusters?q=" + TAG + "&zoom=abc")).isEqualTo(400);
        assertThat(status("/api/v1/courses/map/clusters?q=" + TAG + "&zoom=0")).isEqualTo(200);
        assertThat(status("/api/v1/courses/map/clusters?q=" + TAG + "&zoom=22")).isEqualTo(200);
    }

    // ---------------------------------------------------------------- access

    @Test
    void itIsPublicGetOnlyAndNeedsNoToken() throws Exception {
        assertThat(status("/api/v1/courses/map/clusters?q=" + TAG + "&zoom=8")).isEqualTo(200);
        // Nothing is written: no search_log row for the clusters (the map writes none either).
        Integer before = jdbc.queryForObject("select count(*) from search_log", Integer.class);
        clusters("zoom=8");
        assertThat(jdbc.queryForObject("select count(*) from search_log", Integer.class)).isEqualTo(before);
    }
}
