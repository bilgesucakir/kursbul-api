package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Courses on a map (doc 18). Owner rule: ONLY precise locations are on the map, that is venues that show their exact address
 * and have a real point. A venue that hides its address, or has no coordinates of its own (its point is the district centre), is
 * never on the map, in no area form; its courses stay in the normal search list. Also: grouping, the filters shared with the
 * search, the area forms and their limits, and what is left out. Every request carries {@code q=<tag>} (shared database).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MapTest extends SearchTestBase {

    private static final String TAG = newTag();
    private static final double EXACT_LAT = 40.9912;
    private static final double EXACT_LON = 29.0312;
    private static final double EXACT2_LAT = 40.9633;
    private static final double EXACT2_LON = 29.0701;
    // Hidden points: must never appear in any answer.
    private static final double HIDDEN1_LAT = 40.98713;
    private static final double HIDDEN1_LON = 29.04127;
    private static final double HIDDEN2_LAT = 40.97551;
    private static final double HIDDEN2_LON = 29.05339;
    private static final double HIDDEN_B_LAT = 41.01517;
    private static final double HIDDEN_B_LON = 29.03071;

    private int districtA;
    private int districtB;
    private int cityId;
    private double centreALat;
    private double centreALon;
    private String exactCourse;
    private String exactMusic;
    private String exact2Course;
    private String hiddenCourse1;
    private String hiddenCourse2;
    private String hiddenMusic;
    private String otherDistrictCourse;
    private String noCoordsCourse;
    private String onlineCourse;
    private String draftCourse;
    private final List<String> secrets = new ArrayList<>();
    private boolean built;

    @BeforeEach
    void fixture() throws Exception {
        if (built) {
            return;
        }
        built = true;
        districtA = districtId(34, 0);
        districtB = districtId(34, 3);
        cityId = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, districtA);
        centreALat = jdbc.queryForObject("select st_y(centroid::geometry) from district where id = ?", Double.class, districtA);
        centreALon = jdbc.queryForObject("select st_x(centroid::geometry) from district where id = ?", Double.class, districtA);

        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", TAG + " Harita Kulübü");
        String exact = venueShown(owner, provider, districtA, EXACT_LAT, EXACT_LON, true, true, "ADDR-EXACT-" + TAG, "HALL-EXACT-" + TAG);
        String exact2 = venueShown(owner, provider, districtA, EXACT2_LAT, EXACT2_LON, true, "ADDR-EXACT2-" + TAG, "HALL-EXACT2-" + TAG);
        String hidden1 = venueShown(owner, provider, districtA, HIDDEN1_LAT, HIDDEN1_LON, false, "ADDR-H1-" + TAG, "HALL-H1-" + TAG);
        String hidden2 = venueShown(owner, provider, districtA, HIDDEN2_LAT, HIDDEN2_LON, false, "ADDR-H2-" + TAG, "HALL-H2-" + TAG);
        String hiddenB = venueShown(owner, provider, districtB, HIDDEN_B_LAT, HIDDEN_B_LON, false, "ADDR-HB-" + TAG, "HALL-HB-" + TAG);
        // Shows its address but gave no coordinates: the stored point is the district centre, so it is no precise location.
        String noCoords = noCoordinatesVenue(owner, provider, districtA);

        exactCourse = publish(owner, provider, venueCourse("SPORTS", TAG + " Acik Adres", exact, null));
        exactMusic = publish(owner, provider, venueCourse("MUSIC", TAG + " Acik Piyano", exact, 1000));
        exact2Course = publish(owner, provider, venueCourse("SPORTS", TAG + " Ikinci Acik", exact2, null));
        hiddenCourse1 = publish(owner, provider, venueCourse("SPORTS", TAG + " Gizli Bir", hidden1, null));
        hiddenCourse2 = publish(owner, provider, venueCourse("SPORTS", TAG + " Gizli İki", hidden2, null));
        hiddenMusic = publish(owner, provider, venueCourse("MUSIC", TAG + " Gizli Piyano", hidden1, 1000));
        otherDistrictCourse = publish(owner, provider, venueCourse("SPORTS", TAG + " Baska Ilce", hiddenB, null));
        noCoordsCourse = publish(owner, provider, venueCourse("SPORTS", TAG + " Koordinatsiz", noCoords, null));
        onlineCourse = publish(owner, provider, courseBody("ART", TAG + " Cevrimici"));
        draftCourse = draft(owner, provider, venueCourse("SPORTS", TAG + " Taslak", exact, null));

        for (double v : List.of(HIDDEN1_LAT, HIDDEN1_LON, HIDDEN2_LAT, HIDDEN2_LON, HIDDEN_B_LAT, HIDDEN_B_LON, centreALat, centreALon)) {
            secrets.add(String.valueOf(v));
        }
        secrets.addAll(List.of("ADDR-", "HALL-", owner.email(), owner.accountId(), provider));
    }

    private String noCoordinatesVenue(Login owner, String provider, int district) throws Exception {
        // The API no longer allows "show the exact address" without a pin (400 COORDINATES_REQUIRED), so this is an old row from before
        // V22: created hidden, then switched to "shown" directly in the database. It must stay off the map.
        String body = "{\"showExactAddress\":false,\"addressLine\":\"ADDR-NC-" + TAG + "\",\"districtId\":" + district + ",\"neighborhoodId\":"
                + anyNeighborhoodIn(district) + ",\"primary\":false,\"accessibility\":" + ALL_ANSWERS + "}";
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

    private String map(String query) throws Exception {
        return publicOk("/api/v1/courses/map?q=" + TAG + "&" + query);
    }

    private void mapError(String query, String code) throws Exception {
        MvcResult r = publicGet("/api/v1/courses/map?q=" + TAG + "&" + query);
        assertThat(r.getResponse().getStatus()).as(query + " " + r.getResponse().getContentAsString()).isEqualTo(400);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).as(query).isEqualTo(code);
    }

    private static Set<String> courseIds(String mapJson) {
        return new TreeSet<>(JsonPath.<List<String>>read(mapJson, "$.pins[*].courses[*].id"));
    }

    private Set<String> searchIds(String query) throws Exception {
        return new TreeSet<>(JsonPath.<List<String>>read(publicOk("/api/v1/courses/search?q=" + TAG + "&size=50&" + query), "$.items[*].id"));
    }

    private Set<String> exactSet() {
        return new TreeSet<>(Set.of(exactCourse, exactMusic, exact2Course));
    }

    private void assertNoSecrets(String body) {
        for (String s : secrets) {
            assertThat(body).as("must not contain " + s).doesNotContain(s);
        }
        assertThat(body).doesNotContain("approximate").doesNotContain("ADDR-EXACT").doesNotContain("HALL-EXACT");
    }

    // ---------------------------------------------------------------- the rule

    @Test
    void onlyExactVenuesAreOnTheMapAtTheirOwnPoint() throws Exception {
        String body = map("districtId=" + districtA);
        assertThat(JsonPath.<Integer>read(body, "$.pinCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(body, "$.courseCount")).isEqualTo(3);
        assertThat(JsonPath.<Boolean>read(body, "$.truncated")).isFalse();
        assertThat(courseIds(body)).isEqualTo(exactSet());
        List<Number> lat = JsonPath.read(body, "$.pins[?(@.courseCount==2)].lat");
        List<Number> lng = JsonPath.read(body, "$.pins[?(@.courseCount==2)].lng");
        assertThat(lat.get(0).doubleValue()).isCloseTo(EXACT_LAT, within(1e-9));
        assertThat(lng.get(0).doubleValue()).isCloseTo(EXACT_LON, within(1e-9));
        List<Number> lat2 = JsonPath.read(body, "$.pins[?(@.courseCount==1)].lat");
        assertThat(lat2.get(0).doubleValue()).isCloseTo(EXACT2_LAT, within(1e-9));
        assertThat(body).doesNotContain(hiddenCourse1).doesNotContain(hiddenCourse2).doesNotContain(hiddenMusic).doesNotContain(noCoordsCourse)
                .doesNotContain(otherDistrictCourse).doesNotContain(onlineCourse).doesNotContain(draftCourse);
        assertNoSecrets(body);
    }

    @Test
    void hiddenAddressCoursesAreOnTheMapInNoAreaFormButStayInTheList() throws Exception {
        double d = 0.001;
        List<String> forms = List.of(
                "districtId=" + districtA, "districtId=" + districtB, "cityId=" + cityId,
                "lat=" + HIDDEN1_LAT + "&lng=" + HIDDEN1_LON + "&radiusKm=1",
                "lat=" + centreALat + "&lng=" + centreALon + "&radiusKm=1",
                // A box around a hidden point, and around the district centre: nothing.
                "minLat=" + (HIDDEN1_LAT - d) + "&maxLat=" + (HIDDEN1_LAT + d) + "&minLng=" + (HIDDEN1_LON - d) + "&maxLng=" + (HIDDEN1_LON + d),
                "minLat=" + (centreALat - d) + "&maxLat=" + (centreALat + d) + "&minLng=" + (centreALon - d) + "&maxLng=" + (centreALon + d),
                "minLat=" + (centreALat - 0.3) + "&maxLat=" + (centreALat + 0.3) + "&minLng=" + (centreALon - 0.3) + "&maxLng=" + (centreALon + 0.3));
        for (String form : forms) {
            String body = map(form);
            assertThat(courseIds(body)).as(form).doesNotContain(hiddenCourse1, hiddenCourse2, hiddenMusic, otherDistrictCourse, noCoordsCourse,
                    onlineCourse, draftCourse);
            assertNoSecrets(body);
        }
        assertThat(JsonPath.<Integer>read(map(forms.get(5)), "$.pinCount")).isZero();
        assertThat(JsonPath.<Integer>read(map(forms.get(6)), "$.pinCount")).isZero();
        assertThat(JsonPath.<Integer>read(map("districtId=" + districtB), "$.pinCount")).isZero();
        // The same courses are found by the normal search list.
        assertThat(searchIds("districtId=" + districtA)).contains(hiddenCourse1, hiddenCourse2, hiddenMusic, noCoordsCourse, exactCourse);
    }

    @Test
    void aVenueThatShowsItsAddressButHasNoCoordinatesIsNotOnTheMap() throws Exception {
        assertThat(courseIds(map("districtId=" + districtA))).doesNotContain(noCoordsCourse);
        assertThat(courseIds(map("cityId=" + cityId))).doesNotContain(noCoordsCourse);
        assertThat(searchIds("districtId=" + districtA)).contains(noCoordsCourse);
    }

    // ---------------------------------------------------------------- grouping, visibility

    @Test
    void coursesAtTheSamePointAreGroupedWithACountAndAShortList() throws Exception {
        String body = map("districtId=" + districtA);
        assertThat(JsonPath.<List<Integer>>read(body, "$.pins[?(@.courseCount==2)].courseCount")).containsExactly(2);
        assertThat(JsonPath.<List<String>>read(body, "$.pins[?(@.courseCount==2)].courses[*].id")).containsExactlyInAnyOrder(exactCourse, exactMusic);
        String sel = "$.pins[*].courses[?(@.id=='" + exactMusic + "')]";
        assertThat(JsonPath.<List<String>>read(body, sel + ".name")).containsExactly(TAG + " Acik Piyano");
        assertThat(JsonPath.<List<String>>read(body, sel + ".providerName")).containsExactly(TAG + " Harita Kulübü");
        assertThat(JsonPath.<List<String>>read(body, sel + ".type")).containsExactly("MUSIC");
        assertThat(JsonPath.<List<Object>>read(body, sel + ".branch.id")).hasSize(1);
        assertThat(JsonPath.<List<Number>>read(body, sel + ".monthlyPrice").get(0).doubleValue()).isEqualTo(1000.0);
        assertThat(JsonPath.<List<Boolean>>read(body, "$.pins[*].courses[?(@.id=='" + exactCourse + "')].free")).containsExactly(true);
    }

    @Test
    void theListOfOnePinIsShortButItsCountIsTrue() throws Exception {
        String tag = newTag();
        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", tag + " Kalabalik Kulup");
        String venue = venueShown(owner, provider, districtId(34, 5), 40.9, 29.1, true, true, "ADDR-K-" + tag, "HALL-K-" + tag);
        for (int i = 0; i < 12; i++) {
            publish(owner, provider, venueCourse("SPORTS", tag + " Kurs " + i, venue, null));
        }
        String body = publicOk("/api/v1/courses/map?q=" + tag + "&districtId=" + districtId(34, 5));
        assertThat(JsonPath.<Integer>read(body, "$.pinCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(body, "$.pins[0].courseCount")).isEqualTo(12);
        assertThat(JsonPath.<Integer>read(body, "$.pins[0].courses.length()")).isEqualTo(10);
        assertThat(JsonPath.<Integer>read(body, "$.courseCount")).isEqualTo(12);
    }

    @Test
    void onlineCoursesAreNeverOnTheMap() throws Exception {
        assertThat(courseIds(map("districtId=" + districtA + "&includeOnline=true"))).doesNotContain(onlineCourse);
        mapError("districtId=" + districtA + "&online=true", "ONLINE_NOT_ON_MAP");
        mapError("districtId=" + districtA + "&deliveryModes=ONLINE", "ONLINE_NOT_ON_MAP");
    }

    @Test
    void unpublishedCoursesAndCoursesOfAnInactiveProviderLeaveTheMap() throws Exception {
        String tag = newTag();
        Login owner = manager();
        String provider = createProviderNamed(owner, "CLUB", tag + " Gecici Kulup");
        String venue = venueShown(owner, provider, districtId(34, 6), 40.95, 29.0, true, true, "ADDR-G-" + tag, "HALL-G-" + tag);
        String course = publish(owner, provider, venueCourse("SPORTS", tag + " Gecici Kurs", venue, null));
        String url = "/api/v1/courses/map?q=" + tag + "&districtId=" + districtId(34, 6);
        assertThat(courseIds(publicOk(url))).containsExactly(course);
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", owner.accountId());
        assertThat(JsonPath.<Integer>read(publicOk(url), "$.pinCount")).isZero();
        jdbc.update("update account set status = 'ACTIVE' where id = ?::uuid", owner.accountId());
        assertThat(courseIds(publicOk(url))).containsExactly(course);
        courseAction(owner, provider, course, "unpublish", 200);
        assertThat(JsonPath.<Integer>read(publicOk(url), "$.pinCount")).isZero();
    }

    // ---------------------------------------------------------------- the filters are the search's

    @Test
    void theFiltersAreTheSameAsTheSearch() throws Exception {
        String place = "districtId=" + districtA;
        for (String filter : List.of("", "&types=MUSIC", "&types=SPORTS", "&free=false", "&free=true", "&maxPrice=500", "&minPrice=500",
                "&age=10", "&age=3", "&days=1", "&days=2", "&lessonFormat=GROUP", "&lessonFormat=ONE_TO_ONE",
                "&wheelchairAccessible=true", "&acceptingApplications=true", "&providerTypes=SCHOOL")) {
            Set<String> expected = searchIds(place + filter);
            expected.retainAll(exactSet());
            assertThat(courseIds(map(place + filter))).as("filter " + filter).isEqualTo(expected);
        }
        // Text is folded like the search.
        assertThat(courseIds(publicOk("/api/v1/courses/map?q=" + TAG + " AÇIK PİYANO&" + place))).containsExactly(exactMusic);
        assertThat(courseIds(map(place + "&sort=PRICE&page=3&size=1"))).hasSize(3);
        mapError(place + "&minPrice=10&maxPrice=5", "INVALID_RANGE");
    }

    // ---------------------------------------------------------------- the areas

    @Test
    void nearAPointFindsExactPinsOnly() throws Exception {
        String body = map("lat=40.99&lng=29.03&radiusKm=5");
        assertThat(courseIds(body)).isEqualTo(exactSet());
        assertNoSecrets(body);
        String small = map("lat=40.9912&lng=29.0312&radiusKm=0.5");
        assertThat(JsonPath.<Number>read(small, "$.pins[0].lat").doubleValue()).isCloseTo(EXACT_LAT, within(1e-9));
        assertThat(courseIds(small)).containsExactlyInAnyOrder(exactCourse, exactMusic);
        mapError("lat=40.99", "LOCATION_INCOMPLETE");
        mapError("lat=40.99&lng=29.03&radiusKm=51", "VALIDATION_FAILED");
    }

    @Test
    void aBoundingBoxFindsExactPinsInsideIt() throws Exception {
        double d = 0.001;
        String exactBox = "minLat=" + (EXACT_LAT - d) + "&maxLat=" + (EXACT_LAT + d) + "&minLng=" + (EXACT_LON - d) + "&maxLng=" + (EXACT_LON + d);
        assertThat(courseIds(map(exactBox))).containsExactlyInAnyOrder(exactCourse, exactMusic);
        String wide = "minLat=40.9&maxLat=41.1&minLng=29.0&maxLng=29.1";
        assertThat(courseIds(map(wide))).isEqualTo(exactSet());
        assertNoSecrets(map(wide));
    }

    @Test
    void exactlyOneAreaIsRequiredAndItsSizeIsLimited() throws Exception {
        mapError("sort=NEWEST", "AREA_REQUIRED");
        mapError("districtId=" + districtA + "&cityId=" + cityId + "&lat=40.99&lng=29.03", "AREA_AMBIGUOUS");
        mapError("lat=40.99&lng=29.03&districtId=" + districtA, "AREA_AMBIGUOUS");
        mapError("districtId=" + districtA + "&minLat=40.9&maxLat=41&minLng=29&maxLng=29.1", "AREA_AMBIGUOUS");
        mapError("lat=40.99&lng=29.03&minLat=40.9&maxLat=41&minLng=29&maxLng=29.1", "AREA_AMBIGUOUS");
        mapError("minLat=40.9&maxLat=41", "BOUNDS_INCOMPLETE");
        mapError("minLat=41&maxLat=40.9&minLng=29&maxLng=29.1", "INVALID_RANGE");
        mapError("minLat=40&maxLat=42&minLng=29&maxLng=29.1", "AREA_TOO_LARGE");
        mapError("minLat=40.9&maxLat=41&minLng=28&maxLng=31", "AREA_TOO_LARGE");
        mapError("minLat=95&maxLat=96&minLng=29&maxLng=29.1", "VALIDATION_FAILED");
        assertThat(status("/api/v1/courses/map?q=" + TAG + "&minLat=40.5&maxLat=42&minLng=28&maxLng=30")).isEqualTo(200);
    }

    @Test
    void anAnswerWithoutPinsIsAnEmptyList() throws Exception {
        String body = publicOk("/api/v1/courses/map?q=" + newTag() + "&districtId=" + districtA);
        assertThat(JsonPath.<Integer>read(body, "$.pinCount")).isZero();
        assertThat(JsonPath.<List<Object>>read(body, "$.pins")).isEmpty();
        assertThat(JsonPath.<Boolean>read(body, "$.truncated")).isFalse();
    }
}
