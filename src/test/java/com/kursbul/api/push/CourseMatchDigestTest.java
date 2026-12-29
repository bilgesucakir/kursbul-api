package com.kursbul.api.push;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.client.PushSender;
import com.kursbul.api.service.notification.CourseMatchDigestService;
import com.kursbul.api.service.notification.CourseMatchDigestService.Result;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The weekly "N new courses in your interested branches" digest (NEW_COURSE_MATCH, doc 06, doc 20): on by default, the count, the location rule, the search
 * link, one per week. The database is shared with other test classes, so every test uses its own week far in the future (no other test publishes
 * courses there) and asserts per account. FCM is replaced by the fake of {@link PushTest}.
 */
@Import(PushTest.FakePushConfig.class)
@TestPropertySource(properties = "kursbul.push.async=false")
class CourseMatchDigestTest extends ApplicationTestBase {

    @Autowired
    PushTest.FakePush push;

    @Autowired
    CourseMatchDigestService digest;

    private static String acc(Login who) {
        return "/api/v1/accounts/" + who.accountId();
    }

    private static String token() {
        return "tok_" + random() + ":APA91b-" + random();
    }

    private String phone(Login who) throws Exception {
        String t = token();
        MvcResult r = postAs(who, "/api/v1/accounts/" + who.accountId() + "/devices", json("platform", "ANDROID", "token", t));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return t;
    }

    private void interests(Login who, int... branchIds) throws Exception {
        StringBuilder ids = new StringBuilder();
        for (int id : branchIds) {
            ids.append(ids.isEmpty() ? "" : ",").append(id);
        }
        MvcResult r = mvc.perform(authed(putJson(acc(who) + "/branch-interests", "{\"branchIds\":[" + ids + "]}"), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
    }

    private MvcResult putPreferences(Login who, String body) throws Exception {
        return mvc.perform(authed(putJson(acc(who) + "/notification-preferences", body), who.token())).andReturn();
    }

    private void optIn(Login who) throws Exception {
        MvcResult r = putPreferences(who, "{\"preferences\":[{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":true}]}");
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
    }

    private void home(Login who, Integer districtId) {
        Integer city = districtId == null ? null : jdbc.queryForObject("select city_id from district where id = ?", Integer.class, districtId);
        jdbc.update("update account set home_district_id = ?, home_city_id = ? where id = ?::uuid", districtId, city, who.accountId());
    }

    /** Sets when the course was published (inside or outside the week under test). */
    private void publishedAt(String courseId, OffsetDateTime at) {
        jdbc.update("update course set published_at = ? where id = ?::uuid", at, courseId);
    }

    /** Noon Turkish time on a day. */
    private static OffsetDateTime noon(LocalDate day) {
        return day.atTime(12, 0).atOffset(ZoneOffset.ofHours(3));
    }

    private List<Map<String, Object>> digests(Login who) {
        return jdbc.queryForList("select payload::text as payload from notification where account_id = ?::uuid and type = 'NEW_COURSE_MATCH'",
                who.accountId());
    }

    private String onlyPayload(Login who) {
        List<Map<String, Object>> rows = digests(who);
        assertThat(rows).hasSize(1);
        return (String) rows.getFirst().get("payload");
    }

    @Test
    void anOptedInUserGetsOneDigestForTheWeekWithTheCountAndTheSearchToOpen() throws Exception {
        LocalDate monday = LocalDate.of(2031, 3, 10);
        Org org = org();
        int art = branchOf("ART");
        String a = course(org, "ART", null);
        String b = course(org, "ART", null);
        String old = course(org, "ART", null);
        String sameDay = course(org, "ART", null);
        publishedAt(a, noon(monday.minusDays(7)));             // the first day of the window
        publishedAt(b, noon(monday.minusDays(1)));             // Sunday
        publishedAt(old, noon(monday.minusDays(8)));           // the week before: not counted
        publishedAt(sameDay, noon(monday));                    // the Monday itself: next week's digest

        Login user = plainUser();
        interests(user, art);
        optIn(user);
        String phone = phone(user);

        Result first = digest.run(monday.plusDays(2)); // any day of the week names the same week
        assertThat(first.weekStart()).isEqualTo(monday);
        assertThat(first.failed()).isZero();

        String payload = onlyPayload(user);
        assertThat(read(payload, "$.kind")).isEqualTo("WEEKLY_DIGEST");
        assertThat(jdbc.queryForObject("select (payload->>'courseCount')::int from notification where account_id = ?::uuid and type = 'NEW_COURSE_MATCH'",
                Integer.class, user.accountId())).isEqualTo(2);
        assertThat(read(payload, "$.weekStart")).isEqualTo("2031-03-10");
        assertThat(read(payload, "$.branchIds")).isEqualTo(String.valueOf(art));
        assertThat(read(payload, "$.searchQuery")).isEqualTo("branchIds=" + art);

        PushSender.PushMessage m = push.to(phone).getLast().message();
        assertThat(m.title()).isEqualTo("Bu hafta ilgilendiğiniz branşlarda 2 yeni kurs açıldı");
        assertThat(m.channel()).isEqualTo("courses");
        assertThat(m.data()).containsEntry("type", "NEW_COURSE_MATCH").containsEntry("kind", "WEEKLY_DIGEST").containsEntry("courseCount", "2")
                .containsEntry("searchQuery", "branchIds=" + art).containsEntry("side", "user");

        // a rerun (or a second instance) sends nothing new
        int pushes = push.to(phone).size();
        Result again = digest.run(monday);
        assertThat(again.skipped()).isGreaterThanOrEqualTo(1);
        assertThat(digests(user)).hasSize(1);
        assertThat(push.to(phone)).hasSize(pushes);

        // the inbox shows it like any other notification
        MvcResult inbox = mvc.perform(authed(getReq(
                acc(user) + "/notifications"), user.token())).andReturn();
        assertThat(read(inbox.getResponse().getContentAsString(), "$.items[0].type")).isEqualTo("NEW_COURSE_MATCH");
    }

    @Test
    void sentByDefaultAndNothingWhenSwitchedOffOrWithoutANewCourse() throws Exception {
        LocalDate monday = LocalDate.of(2031, 4, 7);
        Org org = org();
        int art = branchOf("ART");
        publishedAt(course(org, "ART", null), noon(monday.minusDays(3)));

        Login untouched = plainUser(); // never opened the settings: the switch is on by default
        interests(untouched, art);

        Login otherBranch = plainUser(); // opted in, but nothing new in its branches: N = 0, nothing at all
        interests(otherBranch, branchOf("MUSIC"));
        optIn(otherBranch);

        Login switchedOff = plainUser(); // switched on, then off again
        interests(switchedOff, art);
        optIn(switchedOff);
        putPreferences(switchedOff, "{\"preferences\":[{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":false}]}");

        Login noInterests = plainUser();
        optIn(noInterests);

        digest.run(monday);
        assertThat(digests(untouched)).hasSize(1);
        assertThat(digests(otherBranch)).isEmpty();
        assertThat(digests(switchedOff)).isEmpty();
        assertThat(digests(noInterests)).isEmpty();
    }

    @Test
    void withAHomeDistrictOnlyCoursesThereCountAndTheLinkCarriesThePlace() throws Exception {
        LocalDate monday = LocalDate.of(2031, 5, 12);
        Login owner = manager();
        String providerId = createProviderNamed(owner, "CLUB", "Club " + newTag());
        int here = districtId(34, 0);
        int elsewhere = districtId(34, 1);
        String venueHere = venue(owner, providerId, here, 40.99, 29.03, true, true, null, "Test Sokak 1", "Main hall");
        int art = branchOf("ART");
        Map<String, Object> body = courseBody("ART", "Kurs " + newTag());
        body.put("locationMode", "VENUE");
        body.put("locationId", venueHere);
        String atVenue = publish(owner, providerId, body);
        String online = publish(owner, providerId, courseBody("ART", "Kurs " + newTag()));
        publishedAt(atVenue, noon(monday.minusDays(2)));
        publishedAt(online, noon(monday.minusDays(2)));

        Login near = plainUser();
        interests(near, art);
        optIn(near);
        home(near, here);

        Login far = plainUser();
        interests(far, art);
        optIn(far);
        home(far, elsewhere);

        Login anywhere = plainUser(); // no location preference: the venue course and the online course both count
        interests(anywhere, art);
        optIn(anywhere);
        home(anywhere, null);

        digest.run(monday);

        String payload = onlyPayload(near);
        int city = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, here);
        assertThat(jdbc.queryForObject("select (payload->>'courseCount')::int from notification where account_id = ?::uuid and type = 'NEW_COURSE_MATCH'",
                Integer.class, near.accountId())).as("the online course is left out, as in the search the digest opens").isEqualTo(1);
        assertThat(read(payload, "$.searchQuery")).isEqualTo("branchIds=" + art + "&districtId=" + here + "&cityId=" + city);
        assertThat(digests(far)).isEmpty();
        assertThat(jdbc.queryForObject("select (payload->>'courseCount')::int from notification where account_id = ?::uuid and type = 'NEW_COURSE_MATCH'",
                Integer.class, anywhere.accountId())).isEqualTo(2);
    }

    @Test
    void aCourseThatIsNoLongerPublicIsNotCounted() throws Exception {
        LocalDate monday = LocalDate.of(2031, 6, 9);
        Org org = org();
        int art = branchOf("ART");
        String shown = course(org, "ART", null);
        String archived = course(org, "ART", null);
        publishedAt(shown, noon(monday.minusDays(4)));
        publishedAt(archived, noon(monday.minusDays(4)));
        jdbc.update("update course set status = 'ARCHIVED' where id = ?::uuid", archived);

        Login user = plainUser();
        interests(user, art);
        optIn(user);
        digest.run(monday);
        assertThat(jdbc.queryForObject("select (payload->>'courseCount')::int from notification where account_id = ?::uuid and type = 'NEW_COURSE_MATCH'",
                Integer.class, user.accountId())).isEqualTo(1);
    }

    @Test
    void theSwitchIsOnByDefaultAndEverySwitchFitsInOnePut() throws Exception {
        Login user = plainUser();
        MvcResult get = mvc.perform(authed(getReq(
                acc(user) + "/notification-preferences"), user.token())).andReturn();
        String json = get.getResponse().getContentAsString();
        assertThat(read(json, "$.preferences.length()")).isEqualTo("16");
        assertThat(json).contains("{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":true}");

        // the whole list, as a settings screen sends it back
        MvcResult put = putPreferences(user, json.replace("{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":true}",
                "{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":false}"));
        assertThat(put.getResponse().getStatus()).as(put.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(put.getResponse().getContentAsString()).contains("{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":false}");

        Login other = plainUser();
        assertThat(putPreferences(other, "{\"preferences\":[]}").getResponse().getStatus()).isEqualTo(400);
        MvcResult foreign = mvc.perform(authed(putJson(acc(user) + "/notification-preferences",
                "{\"preferences\":[{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":false}]}"), other.token())).andReturn();
        assertThat(foreign.getResponse().getStatus()).isEqualTo(403);
    }
}
