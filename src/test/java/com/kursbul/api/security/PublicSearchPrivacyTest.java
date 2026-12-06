package com.kursbul.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * What the public search may and may not show (API step 5, doc 18). One visible provider with a published course, and
 * everything that must stay hidden: a draft, an archived course, the courses of a provider whose manager account is
 * disabled and of a provider with no manager. Secret strings are seeded into every private field (emails, phone
 * numbers, key people, account ids, invitation address, street address, venue label, exact coordinates) and every
 * public response body is searched for them, like the IDOR matrix does.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PublicSearchPrivacyTest extends SearchTestBase {

    private static final String TAG = newTag();
    private static final double LAT = 40.987654;
    private static final double LON = 29.012345;

    private Login owner;
    private Login staff;
    private String providerId;
    private String visibleCourse;
    private String draftCourse;
    private String archivedCourse;
    private String disabledProviderId;
    private String disabledProviderCourse;
    private String orphanProviderId;
    private String orphanProviderCourse;
    private final List<String> secrets = new ArrayList<>();

    @BeforeEach
    void fixture() throws Exception {
        if (owner != null) {
            return;
        }
        int district = districtId(34, 0);
        owner = manager();
        staff = manager();
        providerId = createProviderNamed(owner, "CLUB", TAG + " Gorunen Kulup");
        addMember(providerId, staff.accountId(), "STAFF");
        String providerEmail = "contact-" + TAG + "@example.test";
        String keyEmail = "keyperson-" + TAG + "@example.test";
        String inviteEmail = "invitee-" + TAG + "@example.test";
        String put = "{\"version\":0,\"providerType\":\"CLUB\",\"name\":\"" + TAG + " Gorunen Kulup\",\"description\":\"A public description\","
                + "\"phone\":\"0532 123 45 67\",\"email\":\"" + providerEmail + "\",\"website\":\"https://example.test/club\","
                + "\"keyPeople\":[{\"name\":\"KeyPersonSecret" + TAG + "\",\"title\":\"Coach\",\"phone\":\"0555 999 88 77\",\"email\":\"" + keyEmail + "\"}]}";
        MvcResult updated = mvc.perform(authed(putJson("/api/v1/providers/" + providerId, put), owner.token())).andReturn();
        assertThat(updated.getResponse().getStatus()).as(updated.getResponse().getContentAsString()).isEqualTo(200);
        MvcResult inv = postAs(owner, "/api/v1/providers/" + providerId + "/invitations", "{\"email\":\"" + inviteEmail + "\",\"role\":\"STAFF\"}");
        assertThat(inv.getResponse().getStatus()).isEqualTo(201);
        String invitationId = read(inv.getResponse().getContentAsString(), "$.id");

        String venue = venue(owner, providerId, district, LAT, LON, true, true, null, "ADDR-SECRET-" + TAG, "HALL-SECRET-" + TAG);

        Map<String, Object> visible = courseBody("SPORTS", TAG + " Gorunen Kurs");
        visible.put("locationMode", "VENUE");
        visible.put("locationId", venue);
        visibleCourse = publish(owner, providerId, visible);

        draftCourse = draft(owner, providerId, courseBody("SPORTS", TAG + " Taslak Kurs"));
        archivedCourse = publish(owner, providerId, courseBody("SPORTS", TAG + " Arsiv Kurs"));
        courseAction(owner, providerId, archivedCourse, "archive", 200);

        // A provider whose only manager account gets disabled (suspended), and one that has no manager at all.
        Login disabledOwner = manager();
        disabledProviderId = createProviderNamed(disabledOwner, "CLUB", TAG + " Askiya Alinan Kulup");
        venue(disabledOwner, disabledProviderId, district, 40.97, 29.01, true, true, null, "ADDR-X", "HALL-X");
        disabledProviderCourse = publish(disabledOwner, disabledProviderId, courseBody("MUSIC", TAG + " Askida Kurs"));
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", disabledOwner.accountId());

        Login orphanOwner = manager();
        orphanProviderId = createProviderNamed(orphanOwner, "CLUB", TAG + " Sahipsiz Kulup");
        venue(orphanOwner, orphanProviderId, district, 40.96, 29.0, true, true, null, "ADDR-Y", "HALL-Y");
        orphanProviderCourse = publish(orphanOwner, orphanProviderId, courseBody("ART", TAG + " Sahipsiz Kurs"));
        jdbc.update("delete from provider_member where provider_id = ?::uuid", orphanProviderId);

        secrets.addAll(List.of(owner.email(), staff.email(), keyEmail, inviteEmail, "KeyPersonSecret" + TAG,
                "+905559998877", "5559998877", owner.accountId(), staff.accountId(),
                invitationId, "ADDR-SECRET-" + TAG, "HALL-SECRET-" + TAG, String.valueOf(LAT), String.valueOf(LON),
                "40.9876", "29.0123", "\"latitude\"", "\"longitude\"", "\"addressLine\"", "\"accountId\"",
                "\"members\"", "\"keyPeople\"", "\"invitations\""));
    }

    private String searchText(String text) throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/courses/search").param("q", text)).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private void assertNoSecrets(String label, String body) {
        for (String secret : secrets) {
            assertThat(body).as(label + " must not contain " + secret).doesNotContain(secret);
        }
    }

    // ---------------------------------------------------------------- visibility

    @Test
    void onlyThePublishedCourseOfAnActiveProviderIsFound() throws Exception {
        String body = publicOk("/api/v1/courses/search?q=" + TAG + "&size=50");
        assertThat(itemNames(body)).containsExactly(TAG + " Gorunen Kurs");
        assertThat(JsonPath.<Integer>read(body, "$.totalElements")).isEqualTo(1);
        assertNoSecrets("course search", body);
        // Still hidden with a distance search and with other filters that would match the hidden courses.
        for (String query : List.of("q=" + TAG + "&lat=40.98&lng=29.01&radiusKm=50", "q=" + TAG + "&types=MUSIC,ART", "q=" + TAG + "&online=true",
                "q=" + TAG + "&sort=PRICE", "q=Kurs")) {
            String result = publicOk("/api/v1/courses/search?size=50&" + query);
            assertThat(result).doesNotContain(TAG + " Taslak").doesNotContain(TAG + " Arsiv").doesNotContain(TAG + " Askida")
                    .doesNotContain(TAG + " Sahipsiz");
        }
    }

    @Test
    void theMapHasNoPinForAVenueThatHidesItsAddressAndNoPrivateData() throws Exception {
        int district = districtId(34, 0);
        // The venue of the visible course hides its address (default): the map has no pin for it at all (it is in the normal list).
        String body = publicOk("/api/v1/courses/map?q=" + TAG + "&districtId=" + district);
        assertThat(JsonPath.<Integer>read(body, "$.pinCount")).isZero();
        assertThat(JsonPath.<List<Object>>read(body, "$.pins")).isEmpty();
        assertThat(body).doesNotContain("approximate").doesNotContain(TAG + " Gorunen Kurs");
        assertNoSecrets("map by district", body);
        assertThat(itemNames(publicOk("/api/v1/courses/search?q=" + TAG + "&size=50"))).containsExactly(TAG + " Gorunen Kurs");
        assertThat(body).doesNotContain(draftCourse).doesNotContain(archivedCourse).doesNotContain(disabledProviderCourse)
                .doesNotContain(orphanProviderCourse).doesNotContain(providerId);
        // Other areas and filters that would reach the hidden courses and the hidden point.
        for (String query : List.of("lat=40.9876&lng=29.0123&radiusKm=1", "lat=40.98&lng=29.01&radiusKm=50&types=MUSIC,ART",
                "minLat=40.9&maxLat=41.1&minLng=28.9&maxLng=29.1", "minLat=40.98765&maxLat=40.98766&minLng=29.01234&maxLng=29.01236",
                "cityId=" + jdbc.queryForObject("select city_id from district where id = ?", Integer.class, district))) {
            String result = publicOk("/api/v1/courses/map?q=" + TAG + "&" + query);
            assertNoSecrets("map " + query, result);
            assertThat(result).doesNotContain(TAG + " Taslak").doesNotContain(TAG + " Arsiv").doesNotContain(TAG + " Askida")
                    .doesNotContain(TAG + " Sahipsiz");
        }
        // A box around the hidden point finds nothing.
        String tiny = publicOk("/api/v1/courses/map?q=" + TAG + "&minLat=40.98765&maxLat=40.98766&minLng=29.01234&maxLng=29.01236");
        assertThat(JsonPath.<Integer>read(tiny, "$.pinCount")).isZero();
    }

    @Test
    void hiddenCoursesAnswerLikeCoursesThatDoNotExist() throws Exception {
        MvcResult missing = publicGet("/api/v1/courses/" + UUID.randomUUID() + "/public");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(missing.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        for (String hidden : List.of(draftCourse, archivedCourse, disabledProviderCourse, orphanProviderCourse)) {
            MvcResult r = publicGet("/api/v1/courses/" + hidden + "/public");
            assertThat(r.getResponse().getStatus()).as(hidden).isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
        }
    }

    // ---------------------------------------------------------------- venue point and transit stops

    @Test
    void thePointNeedsARealPinAndTheSavedStopsAreShownOnlyForVenuesThatShowTheirAddress() throws Exception {
        String tag = newTag();
        int district = districtId(34, 0);
        Login o = manager();
        String pid = createProviderNamed(o, "CLUB", tag + " Durak Kulubu");
        String shown = venueShown(o, pid, district, 40.9911, 29.0311, true, true, "ADDR-A-" + tag, "HALL-A-" + tag);
        String old = venueShown(o, pid, district, 40.9922, 29.0322, false, "ADDR-B-" + tag, "HALL-B-" + tag);
        // An old row: shows its address but never had a pin (created hidden, switched in the database, as before V22).
        jdbc.update("update location set show_exact_address = true, has_coordinates = false where id = ?::uuid", old);
        String hidden = venueShown(o, pid, district, 40.9933, 29.0333, false, "ADDR-C-" + tag, "HALL-C-" + tag);
        for (String loc : List.of(shown, old, hidden)) {
            MvcResult s = postAs(o, "/api/v1/providers/" + pid + "/locations/" + loc + "/transit-stops",
                    "{\"stopName\":\"STOP-" + tag + "\",\"mode\":\"METRO\",\"lineRefs\":[\"M4\"],\"distanceM\":250,\"wheelchair\":\"YES\",\"source\":\"OSM\"}");
            assertThat(s.getResponse().getStatus()).isEqualTo(201);
        }
        Map<String, Object> a = courseBody("SPORTS", tag + " Acik");
        a.put("locationMode", "VENUE");
        a.put("locationId", shown);
        String courseShown = publish(o, pid, a);
        Map<String, Object> b = courseBody("SPORTS", tag + " Eski");
        b.put("locationMode", "VENUE");
        b.put("locationId", old);
        String courseOld = publish(o, pid, b);
        Map<String, Object> c = courseBody("SPORTS", tag + " Gizli");
        c.put("locationMode", "VENUE");
        c.put("locationId", hidden);
        String courseHidden = publish(o, pid, c);

        // Shown with a pin: address, point and the stop.
        String pageA = publicOk("/api/v1/courses/" + courseShown + "/public");
        assertThat(JsonPath.<String>read(pageA, "$.exactVenue.addressLine")).isEqualTo("ADDR-A-" + tag);
        assertThat(JsonPath.<Number>read(pageA, "$.exactVenue.latitude").doubleValue()).isEqualTo(40.9911);
        assertThat(JsonPath.<Integer>read(pageA, "$.transitStops.length()")).isEqualTo(1);
        assertThat(JsonPath.<String>read(pageA, "$.transitStops[0].stopName")).isEqualTo("STOP-" + tag);
        assertThat(JsonPath.<String>read(pageA, "$.transitStops[0].mode")).isEqualTo("METRO");
        assertThat(JsonPath.<List<String>>read(pageA, "$.transitStops[0].lineRefs")).containsExactly("M4");
        assertThat(JsonPath.<Integer>read(pageA, "$.transitStops[0].distanceM")).isEqualTo(250);
        assertThat(JsonPath.<String>read(pageA, "$.transitStops[0].wheelchair")).isEqualTo("YES");

        // Old row: the address is shown, the point is not (no real pin), the stop is shown.
        String pageB = publicOk("/api/v1/courses/" + courseOld + "/public");
        assertThat(JsonPath.<String>read(pageB, "$.exactVenue.addressLine")).isEqualTo("ADDR-B-" + tag);
        assertThat((Object) JsonPath.read(pageB, "$.exactVenue.latitude")).isNull();
        assertThat((Object) JsonPath.read(pageB, "$.exactVenue.longitude")).isNull();
        assertThat(pageB).doesNotContain("40.9922").doesNotContain("29.0322");
        assertThat(JsonPath.<Integer>read(pageB, "$.transitStops.length()")).isEqualTo(1);
        String cards = publicOk("/api/v1/courses/search?q=" + tag + "&size=50");
        assertThat(JsonPath.<List<Map<String, Object>>>read(cards, "$.items[?(@.name=='" + tag + " Eski')].exactVenue").get(0).get("latitude")).isNull();
        assertThat(JsonPath.<List<String>>read(cards, "$.items[?(@.name=='" + tag + " Eski')].exactVenue.addressLine")).containsExactly("ADDR-B-" + tag);

        // Hidden address: no address, no point, and no stops (they would reveal the place).
        String pageC = publicOk("/api/v1/courses/" + courseHidden + "/public");
        assertThat((Object) JsonPath.read(pageC, "$.exactVenue")).isNull();
        assertThat(JsonPath.<Integer>read(pageC, "$.transitStops.length()")).isZero();
        assertThat(pageC).doesNotContain("STOP-" + tag).doesNotContain("ADDR-C-").doesNotContain("40.9933");

        // The provider page lists the same: stops only for the two venues that show their address.
        String provider = publicOk("/api/v1/providers/" + pid + "/public");
        assertThat(JsonPath.<List<Integer>>read(provider, "$.venues[*].transitStops.length()")).containsExactlyInAnyOrder(1, 1, 0);
        assertThat(JsonPath.<List<Object>>read(provider, "$.venues[?(@.exact.addressLine=='ADDR-B-" + tag + "')].exact.latitude").get(0)).isNull();
        assertThat(provider).doesNotContain("ADDR-C-").doesNotContain("40.9933");
        assertThat(provider.split("STOP-" + tag, -1).length - 1).isEqualTo(2);
    }

    @Test
    void publishedCourseDetailIsPublicAndHasNoPrivateData() throws Exception {
        String body = publicOk("/api/v1/courses/" + visibleCourse + "/public");
        assertThat(JsonPath.<String>read(body, "$.name")).isEqualTo(TAG + " Gorunen Kurs");
        assertThat(JsonPath.<String>read(body, "$.provider.name")).isEqualTo(TAG + " Gorunen Kulup");
        assertThat(JsonPath.<String>read(body, "$.districtName")).isNotBlank();
        assertThat((Object) JsonPath.read(body, "$.venueAccessibility.STEP_FREE_ACCESS")).isEqualTo(true);
        assertNoSecrets("course detail", body);
        assertThat(body).doesNotContain("\"id\":\"" + providerId + "\",\"email\"");
        // Distance is rounded to 0.1 km, never the venue's exact point.
        String near = publicOk("/api/v1/courses/search?q=" + TAG + "&lat=40.99&lng=29.03");
        assertThat(JsonPath.<Number>read(near, "$.items[0].distanceKm").doubleValue() * 10).isEqualTo(Math.rint(JsonPath.<Number>read(near, "$.items[0].distanceKm").doubleValue() * 10));
        assertNoSecrets("near me search", near);
    }

    @Test
    void providerSearchAndPublicPageShowOnlyActiveProvidersAndNoPrivateData() throws Exception {
        String search = publicOk("/api/v1/providers/search?q=" + TAG);
        assertThat(JsonPath.<List<String>>read(search, "$.items[*].name")).containsExactly(TAG + " Gorunen Kulup");
        assertNoSecrets("provider search", search);

        String page = publicOk("/api/v1/providers/" + providerId + "/public");
        assertThat(JsonPath.<String>read(page, "$.name")).isEqualTo(TAG + " Gorunen Kulup");
        assertThat(JsonPath.<String>read(page, "$.description")).isEqualTo("A public description");
        assertThat(JsonPath.<String>read(page, "$.website")).isEqualTo("https://example.test/club");
        assertThat(JsonPath.<List<String>>read(page, "$.courses[*].name")).containsExactly(TAG + " Gorunen Kurs");
        assertThat(JsonPath.<Integer>read(page, "$.publishedCourseCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(page, "$.venues.length()")).isEqualTo(1);
        assertNoSecrets("provider page", page);
        assertThat(page).doesNotContain(draftCourse).doesNotContain(archivedCourse).doesNotContain(TAG + " Taslak").doesNotContain(TAG + " Arsiv");

        MvcResult missing = publicGet("/api/v1/providers/" + UUID.randomUUID() + "/public");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(missing.getResponse().getContentAsString(), "$.code")).isEqualTo("PROVIDER_NOT_FOUND");
        for (String hidden : List.of(disabledProviderId, orphanProviderId)) {
            MvcResult r = publicGet("/api/v1/providers/" + hidden + "/public");
            assertThat(r.getResponse().getStatus()).as(hidden).isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
        }
    }

    @Test
    void aProviderThatWasHiddenReturnsWhenAManagerIsActiveAgain() throws Exception {
        String tag2 = newTag();
        Login temp = manager();
        String id = createProviderNamed(temp, "CLUB", tag2 + " Gecici Kulup");
        venue(temp, id, districtId(34, 0), 40.95, 29.0, true, true, null, "ADDR-Z", "HALL-Z");
        publish(temp, id, courseBody("ART", tag2 + " Gecici Kurs"));
        assertThat(searchText(tag2 + " gecici")).contains("Gecici Kurs");
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", temp.accountId());
        assertThat(searchText(tag2 + " gecici")).doesNotContain("Gecici Kurs");
        jdbc.update("update account set status = 'ACTIVE' where id = ?::uuid", temp.accountId());
        assertThat(searchText(tag2 + " gecici")).contains("Gecici Kurs");
        // Unpublishing hides it at once.
        String courseId = jdbc.queryForObject("select id::text from course where provider_id = ?::uuid", String.class, id);
        courseAction(temp, id, courseId, "unpublish", 200);
        assertThat(searchText(tag2 + " gecici")).doesNotContain("Gecici Kurs");
        assertThat(status("/api/v1/courses/" + courseId + "/public")).isEqualTo(404);
    }

    // ---------------------------------------------------------------- read only and the rest stays protected

    @Test
    void publicEndpointsDoNotAcceptWrites() throws Exception {
        Login user = plainUser();
        List<String> urls = List.of("/api/v1/courses/search", "/api/v1/courses/map", "/api/v1/courses/" + visibleCourse + "/public", "/api/v1/providers/search",
                "/api/v1/providers/" + providerId + "/public");
        for (String url : urls) {
            for (HttpMethod method : List.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.DELETE, HttpMethod.PATCH)) {
                MvcResult anonymous = mvc.perform(request(method, url).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
                assertThat(anonymous.getResponse().getStatus()).as(method + " " + url + " without a token").isEqualTo(401);
                MvcResult asUser = mvc.perform(authed(request(method, url).contentType(MediaType.APPLICATION_JSON).content("{}"), user.token())).andReturn();
                assertThat(asUser.getResponse().getStatus()).as(method + " " + url + " as a user").isIn(400, 403, 405);
                MvcResult asOwner = mvc.perform(authed(request(method, url).contentType(MediaType.APPLICATION_JSON).content("{}"), owner.token())).andReturn();
                assertThat(asOwner.getResponse().getStatus()).as(method + " " + url + " as the owner").isIn(400, 403, 405);
            }
        }
        // Nothing changed.
        assertThat(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, visibleCourse)).isEqualTo(TAG + " Gorunen Kurs");
    }

    // ---------------------------------------------------------------- beacons (doc 22)

    private MvcResult beacon(String courseId, String event, String body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/courses/" + courseId + "/events/" + event)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private long counterRows(String courseId) {
        return jdbc.queryForObject("select count(*) from course_daily_counter where course_id = ?::uuid", Long.class, courseId);
    }

    @Test
    void beaconsWorkWithoutATokenForTheVisibleCourseOnly() throws Exception {
        assertThat(beacon(visibleCourse, "contact-tap", "{\"kind\":\"PHONE\"}").getResponse().getStatus()).isEqualTo(204);
        assertThat(beacon(visibleCourse, "apply-start", "").getResponse().getStatus()).isEqualTo(204);
        assertThat(counterRows(visibleCourse)).isGreaterThanOrEqualTo(1);

        MvcResult missing = beacon(UUID.randomUUID().toString(), "apply-start", "");
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(missing.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        for (String hidden : List.of(draftCourse, archivedCourse, disabledProviderCourse, orphanProviderCourse)) {
            for (String event : List.of("contact-tap", "apply-start")) {
                MvcResult r = beacon(hidden, event, "{\"kind\":\"EMAIL\"}");
                assertThat(r.getResponse().getStatus()).as(event + " " + hidden).isEqualTo(404);
                assertThat(r.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
            }
            assertThat(counterRows(hidden)).as("no counter row for " + hidden).isZero();
        }
        // A bad kind is a 400, nothing is counted.
        assertThat(beacon(visibleCourse, "contact-tap", "{\"kind\":\"CARRIER_PIGEON\"}").getResponse().getStatus()).isEqualTo(400);
        assertThat(beacon(visibleCourse, "contact-tap", "{}").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void beaconsAreWriteOnlyAndOtherMethodsNeedAToken() throws Exception {
        for (String event : List.of("contact-tap", "apply-start")) {
            String url = "/api/v1/courses/" + visibleCourse + "/events/" + event;
            assertThat(status(url)).as("GET " + url).isEqualTo(401);
            for (HttpMethod method : List.of(HttpMethod.PUT, HttpMethod.DELETE, HttpMethod.PATCH)) {
                MvcResult r = mvc.perform(request(method, url).contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
                assertThat(r.getResponse().getStatus()).as(method + " " + url).isEqualTo(401);
            }
        }
        // An answer carries nothing but the status.
        assertThat(beacon(visibleCourse, "apply-start", "").getResponse().getContentAsString()).isEmpty();
    }

    @Test
    void therestOfTheApiStillNeedsAToken() throws Exception {
        List<String> urls = List.of(
                "/api/v1/providers/" + providerId,
                "/api/v1/providers/" + providerId + "/courses",
                "/api/v1/providers/" + providerId + "/courses/" + visibleCourse,
                "/api/v1/providers/" + providerId + "/locations",
                "/api/v1/providers/" + providerId + "/members",
                "/api/v1/providers/" + providerId + "/invitations",
                "/api/v1/accounts/" + owner.accountId(),
                "/api/v1/accounts/" + owner.accountId() + "/provider",
                "/api/v1/courses/" + visibleCourse,
                "/api/v1/courses",
                "/api/v1/courses/search/extra",
                "/api/v1/courses/map/extra",
                "/api/v1/courses/" + visibleCourse + "/public/extra",
                "/api/v1/courses/" + visibleCourse + "/events/contact-tap",
                "/api/v1/courses/" + visibleCourse + "/events/apply-start",
                "/api/v1/providers/" + providerId + "/stats/overview",
                "/api/v1/providers/" + providerId + "/activity",
                "/api/v1/providers/" + providerId + "/public/extra",
                "/api/v1/something-else");
        for (String url : urls) {
            assertThat(status(url)).as("GET " + url + " without a token").isEqualTo(401);
        }
    }

    @Test
    void aPublicRouteIsNotAWayAroundOwnerOnlyRoutes() throws Exception {
        // The owner's private page works with a token, and a stranger's token does not open it: public does not mean open.
        Login stranger = manager();
        MvcResult own = mvc.perform(authed(getReq("/api/v1/providers/" + providerId), owner.token())).andReturn();
        assertThat(own.getResponse().getStatus()).isEqualTo(200);
        MvcResult other = mvc.perform(authed(getReq("/api/v1/providers/" + providerId), stranger.token())).andReturn();
        assertThat(other.getResponse().getStatus()).isEqualTo(403);
        MvcResult draftOfOther = mvc.perform(authed(getReq("/api/v1/providers/" + providerId + "/courses/" + draftCourse), stranger.token())).andReturn();
        assertThat(draftOfOther.getResponse().getStatus()).isEqualTo(403);
    }

    // ---------------------------------------------------------------- pictures (doc 25)

    @org.springframework.beans.factory.annotation.Autowired
    private com.kursbul.api.support.InMemoryImageStorage imageStorage;

    private String uploadPicture(org.springframework.http.HttpMethod method, String url) throws Exception {
        MvcResult r = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(method, url)
                .file(new org.springframework.mock.web.MockMultipartFile("file", "p.jpg", "image/jpeg",
                        com.kursbul.api.support.TestImages.jpegWithExif(com.kursbul.api.support.TestImages.quadrants(640, 480), 1)))
                .header("Authorization", "Bearer " + owner.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isIn(200, 201);
        return r.getResponse().getContentAsString();
    }

    @Test
    void pictureAddressesAreAlwaysPublicOnesAndTheHiddenVenuesPhotosNeverShow() throws Exception {
        String base = "/api/v1/providers/" + providerId;
        String venueId = read(mvc.perform(authed(getReq(base + "/locations"), owner.token())).andReturn().getResponse().getContentAsString(), "$[0].id");
        assertThat(jdbc.queryForObject("select show_exact_address from location where id = ?::uuid", Boolean.class, venueId)).isFalse();
        String venuePhoto = uploadPicture(org.springframework.http.HttpMethod.POST, base + "/locations/" + venueId + "/photos");
        String coursePhoto = uploadPicture(org.springframework.http.HttpMethod.POST, base + "/courses/" + visibleCourse + "/photos");
        String logo = uploadPicture(org.springframework.http.HttpMethod.PUT, base + "/logo");
        String venueKey = com.kursbul.api.support.InMemoryImageStorage.keyOf(read(venuePhoto, "$.urls.small"));
        String venueFolder = venueKey.substring(0, venueKey.lastIndexOf('/'));

        List<String> bodies = List.of(publicOk("/api/v1/courses/" + visibleCourse + "/public"), publicOk("/api/v1/providers/" + providerId + "/public"),
                searchText(TAG), publicOk("/api/v1/courses/map?q=" + TAG + "&districtId=" + districtId(34, 0)), publicOk("/api/v1/providers/search?q=" + TAG));
        for (String body : bodies) {
            assertNoSecrets("public picture output", body);
            // Hidden venue: its photo and its folder are nowhere.
            assertThat(body).doesNotContain(venueFolder).doesNotContain(read(venuePhoto, "$.id"));
            // No storage address, no bucket, no signature: every address is under the public base.
            assertThat(body).doesNotContain("r2.cloudflarestorage").doesNotContain("kursbul-images").doesNotContain("X-Amz").doesNotContain("Signature");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://[^\"]+").matcher(body);
            while (m.find()) {
                String url = m.group();
                if (url.contains("/img/")) {
                    assertThat(url).startsWith(com.kursbul.api.support.InMemoryImageStorage.PUBLIC_BASE + "/img/");
                }
            }
        }
        assertThat(bodies.get(0)).contains(read(coursePhoto, "$.id"));
        assertThat(bodies.get(1)).contains(read(logo, "$.id"));
        // The same picture ids are known to the owner's own answers, so the above is not vacuous.
        String own = mvc.perform(authed(getReq(base + "/locations/" + venueId), owner.token())).andReturn().getResponse().getContentAsString();
        assertThat(own).contains(read(venuePhoto, "$.id"));
        // Not even a search for the file names finds anything.
        assertThat(itemNames(searchText("p.jpg"))).isEmpty();
        imageStorage.reset();
    }
}
