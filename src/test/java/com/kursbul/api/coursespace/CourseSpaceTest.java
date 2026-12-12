package com.kursbul.api.coursespace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.entity.account.enums.OneTimeCodePurpose;
import com.kursbul.api.mail.ApplicationNoticeEmail.Kind;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The course space, notifications and notification preferences (API step 7, doc 20): staff CRUD and validation,
 * ordering, upcoming and past, membership that ends at once, one notification per account, the combined upcoming
 * events, the read-only archived course, the member list without account data, the inbox, the preferences and the
 * application emails that respect them. Every test builds its own courses and accounts (one shared organisation).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CourseSpaceTest extends ApplicationTestBase {

    private Org org;

    @BeforeEach
    void fixture() throws Exception {
        if (org == null) {
            org = org();
        }
    }

    // ---------------------------------------------------------------- helpers

    private MvcResult call(String method, Login who, String url, String body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (who != null) {
            b.header("Authorization", "Bearer " + who.token());
        }
        return mvc.perform(b).andReturn();
    }

    private String ok(String method, Login who, String url, String body, int status) throws Exception {
        MvcResult r = call(method, who, url, body);
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " " + r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private String get(Login who, String url) throws Exception {
        return ok("GET", who, url, null, 200);
    }

    private String codeOf(String method, Login who, String url, String body, int status) throws Exception {
        return read(ok(method, who, url, body, status), "$.code");
    }

    private String space(String courseId) {
        return "/api/v1/providers/" + org.providerId() + "/courses/" + courseId;
    }

    private String mine(Login who, String courseId) {
        return "/api/v1/accounts/" + who.accountId() + "/courses/" + courseId;
    }

    private String artCourse() throws Exception {
        return course(org, "ART", null);
    }

    private String oneToOneCourse() throws Exception {
        return course(org, "ART", b -> b.put("lessonFormat", "ONE_TO_ONE"));
    }

    /** A new account whose child (first name given) is applied to and accepted in the course. */
    private Login member(String courseId, String childFirst) throws Exception {
        Login parent = plainUser();
        accept(parent, courseId, childFirst);
        return parent;
    }

    /** Applies for a child of the account and lets the owner accept it; returns the application id. */
    private String accept(Login parent, String courseId, String childFirst) throws Exception {
        String id = applicationId(submit(parent, childBody(courseId, childFirst, kidName())));
        act(org.owner(), org, id, "accept");
        return id;
    }

    /** A letters-only last name (names allow no digits). */
    private static String kidName() {
        StringBuilder sb = new StringBuilder("Kid");
        for (char ch : newTag().toCharArray()) {
            sb.append((char) (Character.isDigit(ch) ? ch - 48 + 107 : ch));
        }
        return sb.toString();
    }

    private static String announcementJson(String title, String body, Boolean pinned) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("body", body);
        if (pinned != null) {
            m.put("pinned", pinned);
        }
        return toJson(m);
    }

    private static Map<String, Object> event(String title, Instant start, Instant end) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("startsAt", start.toString());
        if (end != null) {
            m.put("endsAt", end.toString());
        }
        return m;
    }

    private String postAnnouncement(String courseId, String title) throws Exception {
        return read(ok("POST", org.owner(), space(courseId) + "/announcements", announcementJson(title, "Body of " + title, null), 201), "$.id");
    }

    private String postEvent(String courseId, String title, Instant start, Instant end) throws Exception {
        return read(ok("POST", org.owner(), space(courseId) + "/events", toJson(event(title, start, end)), 201), "$.id");
    }

    private List<String> titles(String pageJson) {
        return JsonPath.read(pageJson, "$.items[*].title");
    }

    private List<String> values(String json, String path) {
        return JsonPath.read(json, path);
    }

    private int count(String accountId, String type) {
        return jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = ?", Integer.class, accountId, type);
    }

    // ---------------------------------------------------------------- staff: announcements

    @Test
    void staffPostsEditsAndDeletesAnnouncementsAndPinnedComeFirst() throws Exception {
        String c = artCourse();
        String base = space(c) + "/announcements";
        String first = read(ok("POST", org.owner(), base, announcementJson("  First  ", "Bring a bottle", null), 201), "$.id");
        String second = read(ok("POST", org.staff(), base, announcementJson("Second", "Hours change", false), 201), "$.id");
        ok("POST", org.owner(), base, announcementJson("Rules", "No phones", true), 201);
        ok("POST", org.owner(), base, announcementJson("Third", "Saturday off", null), 201);

        // Pinned first, then newest. The title was trimmed. The author's account is not shown.
        String list = get(org.owner(), base);
        assertThat(titles(list)).containsExactly("Rules", "Third", "Second", "First");
        assertThat(list).doesNotContain("author").doesNotContain(org.owner().accountId()).doesNotContain(org.staff().accountId());
        assertThat(read(list, "$.totalElements")).isEqualTo("4");
        assertThat(titles(get(org.owner(), base + "?size=2&page=1"))).containsExactly("Second", "First");

        // Update (staff too): full replace, pinning moves it up.
        String updated = ok("PUT", org.staff(), base + "/" + first, announcementJson("First (edited)", "New text", true), 200);
        assertThat(read(updated, "$.pinned")).isEqualTo("true");
        assertThat(titles(get(org.owner(), base))).containsExactly("Rules", "First (edited)", "Third", "Second");
        assertThat(read(get(org.owner(), base + "/" + first), "$.body")).isEqualTo("New text");

        // Delete.
        assertThat(call("DELETE", org.staff(), base + "/" + second, null).getResponse().getStatus()).isEqualTo(204);
        assertThat(codeOf("GET", org.owner(), base + "/" + second, null, 404)).isEqualTo("ANNOUNCEMENT_NOT_FOUND");
        assertThat(codeOf("DELETE", org.owner(), base + "/" + second, null, 404)).isEqualTo("ANNOUNCEMENT_NOT_FOUND");
        assertThat(titles(get(org.owner(), base))).hasSize(3);

        // The log has ids and counts only.
        List<String> details = jdbc.queryForList("select details::text from activity_log where action = 'ANNOUNCEMENT_CREATED' and target_id = ?::uuid", String.class, first);
        assertThat(details).hasSize(1);
        assertThat(details.get(0)).contains("courseId").doesNotContain("First").doesNotContain("bottle");
        assertThat(jdbc.queryForObject("select count(*) from activity_log where action = 'ANNOUNCEMENT_UPDATED' and target_id = ?::uuid", Integer.class, first)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from activity_log where action = 'ANNOUNCEMENT_DELETED' and target_id = ?::uuid", Integer.class, second)).isEqualTo(1);
    }

    @Test
    void announcementValidation() throws Exception {
        String c = artCourse();
        String base = space(c) + "/announcements";
        assertThat(ok("POST", org.owner(), base, announcementJson("x".repeat(150), "y".repeat(5000), null), 201)).contains("\"pinned\":false");
        for (String bad : List.of(announcementJson("x".repeat(151), "ok", null), announcementJson("ok", "y".repeat(5001), null),
                announcementJson("   ", "ok", null), announcementJson("ok", "", null), "{\"title\":\"only title\"}")) {
            assertThat(codeOf("POST", org.owner(), base, bad, 400)).as(bad.length() > 100 ? "long" : bad).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"t\",\"body\":\"b\",\"courseId\":\"" + c + "\"}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"t\",\"body\":\"b\",\"authorAccountId\":\"" + org.owner().accountId() + "\"}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"t\",\"body\":\"b\",\"pinned\":\"maybe\"}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("GET", org.owner(), base + "?size=101", null, 400)).isEqualTo("VALIDATION_FAILED");
        String id = postAnnouncement(c, "Valid");
        assertThat(codeOf("PUT", org.owner(), base + "/" + id, announcementJson("x".repeat(151), "b", null), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(read(get(org.owner(), base + "/" + id), "$.title")).isEqualTo("Valid");
    }

    // ---------------------------------------------------------------- staff: events

    @Test
    void staffPostsEventsAndValidationHolds() throws Exception {
        String c = artCourse();
        String base = space(c) + "/events";
        Instant start = Instant.now().plus(Duration.ofDays(3));
        Map<String, Object> full = event("Recital", start, start.plus(Duration.ofHours(2)));
        full.put("place", "Main hall");
        full.put("description", "End of season show");
        full.put("linkUrl", "https://example.test/recital");
        String created = ok("POST", org.owner(), base, toJson(full), 201);
        String id = read(created, "$.id");
        assertThat(read(created, "$.place")).isEqualTo("Main hall");
        assertThat(read(created, "$.linkUrl")).isEqualTo("https://example.test/recital");
        assertThat(read(created, "$.courseId")).isEqualTo(c);

        // Update, with and without the optional fields.
        Map<String, Object> changed = event("Recital (moved)", start.plus(Duration.ofDays(1)), null);
        assertThat(read(ok("PUT", org.staff(), base + "/" + id, toJson(changed), 200), "$.title")).isEqualTo("Recital (moved)");
        String again = get(org.owner(), base + "/" + id);
        assertThat(again).contains("\"place\":null").contains("\"endsAt\":null").contains("\"linkUrl\":null");

        // Validation.
        assertThat(codeOf("POST", org.owner(), base, toJson(event("Bad time", start, start.minusSeconds(1))), 400)).isEqualTo("EVENT_END_BEFORE_START");
        ok("POST", org.owner(), base, toJson(event("Same time", start, start)), 201);
        for (String link : List.of("javascript:alert(1)", "ftp://example.test/x", "example.test/no-scheme", "https://user:pw@example.test/", "https://exa mple.test/",
                "https://example.test/" + "a".repeat(300))) {
            Map<String, Object> m = event("Bad link", start, null);
            m.put("linkUrl", link);
            assertThat(codeOf("POST", org.owner(), base, toJson(m), 400)).as(link).isEqualTo("INVALID_URL");
        }
        Map<String, Object> longPlace = event("Long place", start, null);
        longPlace.put("place", "p".repeat(201));
        assertThat(codeOf("POST", org.owner(), base, toJson(longPlace), 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> longDesc = event("Long description", start, null);
        longDesc.put("description", "d".repeat(2001));
        assertThat(codeOf("POST", org.owner(), base, toJson(longDesc), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(codeOf("POST", org.owner(), base, toJson(event("t".repeat(151), start, null)), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"No start\"}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"t\",\"startsAt\":\"not a time\"}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("POST", org.owner(), base, "{\"title\":\"t\",\"startsAt\":\"" + start + "\",\"registration\":true}", 400)).isEqualTo("INVALID_REQUEST");

        // Delete.
        assertThat(call("DELETE", org.owner(), base + "/" + id, null).getResponse().getStatus()).isEqualTo(204);
        assertThat(codeOf("GET", org.owner(), base + "/" + id, null, 404)).isEqualTo("EVENT_NOT_FOUND");
        assertThat(jdbc.queryForObject("select details::text from activity_log where action = 'EVENT_CREATED' and target_id = ?::uuid", String.class, id))
                .doesNotContain("Recital").doesNotContain("Main hall").doesNotContain("example.test");
    }

    @Test
    void upcomingAndPastEvents() throws Exception {
        String c = artCourse();
        Instant now = Instant.now();
        postEvent(c, "Old match", now.minus(Duration.ofDays(5)), now.minus(Duration.ofDays(5)).plus(Duration.ofHours(2)));
        postEvent(c, "Old camp", now.minus(Duration.ofDays(9)), null);
        postEvent(c, "Later", now.plus(Duration.ofDays(10)), null);
        postEvent(c, "Soon", now.plus(Duration.ofDays(2)), now.plus(Duration.ofDays(2)).plusSeconds(3600));
        postEvent(c, "Running now", now.minus(Duration.ofHours(1)), now.plus(Duration.ofHours(1)));
        postEvent(c, "Started, no end", now.minus(Duration.ofMinutes(30)), null);
        Login m = member(c, "Upc");

        String base = space(c) + "/events";
        assertThat(titles(get(org.owner(), base))).containsExactly("Running now", "Soon", "Later");
        assertThat(titles(get(org.owner(), base + "?past=true"))).containsExactly("Started, no end", "Old match", "Old camp");
        // The member sees the same lists, read only.
        assertThat(titles(get(m, mine(m, c) + "/events"))).containsExactly("Running now", "Soon", "Later");
        assertThat(titles(get(m, mine(m, c) + "/events?past=true"))).containsExactly("Started, no end", "Old match", "Old camp");
        assertThat(titles(get(m, mine(m, c) + "/events?size=1&page=2"))).containsExactly("Later");
        assertThat(call("POST", m, mine(m, c) + "/events", toJson(event("Mine", now, null))).getResponse().getStatus()).isEqualTo(405);
        assertThat(call("POST", m, mine(m, c) + "/announcements", announcementJson("t", "b", null)).getResponse().getStatus()).isEqualTo(405);
        assertThat(call("DELETE", m, mine(m, c) + "/events/" + random(), null).getResponse().getStatus()).isEqualTo(405);
    }

    // ---------------------------------------------------------------- members

    @Test
    void membersSeeTheSpaceOnlyWhileAccepted() throws Exception {
        String c = artCourse();
        String ann = postAnnouncement(c, "Secret schedule");
        String ev = postEvent(c, "Secret camp", Instant.now().plus(Duration.ofDays(4)), null);
        Login parent = plainUser();
        String appId = applicationId(submit(parent, childBody(c, "Mina", kidName())));
        String missing = "/api/v1/accounts/" + parent.accountId() + "/courses/" + random();

        // Applied but not accepted: the same 404 as for a course that does not exist.
        List<String> routes = List.of("/announcements", "/announcements/" + ann, "/events", "/events/" + ev);
        String missingBody = ok("GET", parent, missing + "/announcements", null, 404);
        for (String r : routes) {
            String body = ok("GET", parent, mine(parent, c) + r, null, 404);
            assertThat(body).as(r).isEqualTo(missingBody).doesNotContain("Secret");
        }
        assertThat(read(missingBody, "$.code")).isEqualTo("COURSE_NOT_FOUND");

        // IN_REVIEW is no membership either; ACCEPTED is.
        act(org.owner(), org, appId, "review");
        ok("GET", parent, mine(parent, c) + "/announcements", null, 404);
        act(org.owner(), org, appId, "accept");
        assertThat(titles(get(parent, mine(parent, c) + "/announcements"))).containsExactly("Secret schedule");
        assertThat(read(get(parent, mine(parent, c) + "/announcements/" + ann), "$.body")).isEqualTo("Body of Secret schedule");
        assertThat(read(get(parent, mine(parent, c) + "/events/" + ev), "$.title")).isEqualTo("Secret camp");
        // An announcement of another course of the same provider is a 404, too.
        String otherCourse = artCourse();
        String otherAnn = postAnnouncement(otherCourse, "Other course");
        assertThat(codeOf("GET", parent, mine(parent, c) + "/announcements/" + otherAnn, null, 404)).isEqualTo("ANNOUNCEMENT_NOT_FOUND");
        assertThat(codeOf("GET", parent, mine(parent, otherCourse) + "/announcements", null, 404)).isEqualTo("COURSE_NOT_FOUND");

        // Leaving ends the access at once.
        assertThat(applicantPost(parent, appId, "leave").getResponse().getStatus()).isEqualTo(200);
        for (String r : routes) {
            assertThat(ok("GET", parent, mine(parent, c) + r, null, 404)).as(r).isEqualTo(missingBody);
        }
        assertThat(titles(get(parent, "/api/v1/accounts/" + parent.accountId() + "/events"))).isEmpty();

        // Removed by the staff: the same. Applying again and being accepted brings the access back.
        String again = applicationId(submit(parent, childBody(c, "Mina", kidName())));
        act(org.owner(), org, again, "accept");
        ok("GET", parent, mine(parent, c) + "/announcements", null, 200);
        assertThat(act(org.staff(), org, again, "remove")).contains("REMOVED");
        ok("GET", parent, mine(parent, c) + "/announcements", null, 404);
        ok("GET", parent, mine(parent, c) + "/events/" + ev, null, 404);

        // Withdrawn before the decision: never a member.
        Login other = plainUser();
        String w = applicationId(submit(other, childBody(c, "Wi", kidName())));
        assertThat(applicantPost(other, w, "withdraw").getResponse().getStatus()).isEqualTo(200);
        ok("GET", other, mine(other, c) + "/announcements", null, 404);
    }

    @Test
    void theSpaceWorksForOneToOneCoursesToo() throws Exception {
        String c = oneToOneCourse();
        postAnnouncement(c, "Lesson moved");
        postEvent(c, "Exam day", Instant.now().plus(Duration.ofDays(6)), null);
        Login m = member(c, "Solo");
        assertThat(titles(get(m, mine(m, c) + "/announcements"))).containsExactly("Lesson moved");
        assertThat(titles(get(m, "/api/v1/accounts/" + m.accountId() + "/events"))).containsExactly("Exam day");
    }

    @Test
    void theMemberListShowsStudentNamesOnly() throws Exception {
        String c = artCourse();
        Login parent = plainUser();
        String a1 = accept(parent, c, "Zeynep");
        String a2 = accept(parent, c, "Ali");
        Login pending = plainUser();
        submit(pending, childBody(c, "Pendingkid", kidName()));
        Login left = plainUser();
        String leftApp = accept(left, c, "Leftkid");
        applicantPost(left, leftApp, "leave");

        String list = get(org.staff(), space(c) + "/members");
        assertThat(values(list, "$.items[*].applicantFirstName")).containsExactly("Ali", "Zeynep");
        assertThat(values(list, "$.items[*].applicationId")).containsExactlyInAnyOrder(a1, a2);
        assertThat(read(list, "$.totalElements")).isEqualTo("2");
        assertThat(list).doesNotContain("Pendingkid").doesNotContain("Leftkid");
        assertThat(list).doesNotContain(parent.email()).doesNotContain(parent.accountId()).doesNotContain("accountId").doesNotContain("email")
                .doesNotContain("phone").doesNotContain("+90").doesNotContain("Guardian");
        Map<String, Object> first = JsonPath.read(list, "$.items[0]");
        assertThat(first.keySet()).containsExactlyInAnyOrder("applicationId", "applicantFirstName", "applicantLastName", "acceptedAt");
        assertThat(first.get("acceptedAt")).isNotNull();
        // Removing a member is the application's own action (doc 19).
        act(org.owner(), org, a1, "remove");
        assertThat(values(get(org.staff(), space(c) + "/members"), "$.items[*].applicantFirstName")).containsExactly("Ali");
        // The member himself cannot read the list.
        assertThat(codeOf("GET", parent, space(c) + "/members", null, 403)).isEqualTo("FORBIDDEN");
    }

    // ---------------------------------------------------------------- notifications

    @Test
    void aParentWithTwoAcceptedChildrenGetsOneNotificationPerPostAndContentIsNotDuplicated() throws Exception {
        String c = artCourse();
        Login parent = plainUser();
        accept(parent, c, "Eda");
        accept(parent, c, "Efe");
        Login solo = member(c, "Solo");
        Login pending = plainUser();
        submit(pending, childBody(c, "Notyet", kidName()));
        Login stranger = plainUser();

        String ann = postAnnouncement(c, "Cancelled today");
        String ev = postEvent(c, "Camp", Instant.now().plus(Duration.ofDays(3)), null);

        assertThat(count(parent.accountId(), "NEW_ANNOUNCEMENT")).isEqualTo(1);
        assertThat(count(parent.accountId(), "NEW_EVENT")).isEqualTo(1);
        assertThat(count(solo.accountId(), "NEW_ANNOUNCEMENT")).isEqualTo(1);
        assertThat(count(pending.accountId(), "NEW_ANNOUNCEMENT")).isZero();
        assertThat(count(stranger.accountId(), "NEW_ANNOUNCEMENT")).isZero();
        assertThat(count(org.owner().accountId(), "NEW_ANNOUNCEMENT")).isZero();
        // One announcement exists once, not per child.
        assertThat(titles(get(parent, mine(parent, c) + "/announcements"))).containsExactly("Cancelled today");
        assertThat(titles(get(parent, "/api/v1/accounts/" + parent.accountId() + "/events"))).containsExactly("Camp");

        // The payload holds ids only.
        String inbox = get(parent, "/api/v1/accounts/" + parent.accountId() + "/notifications");
        assertThat(values(inbox, "$.items[*].type")).contains("NEW_EVENT", "NEW_ANNOUNCEMENT");
        assertThat(values(inbox, "$.items[?(@.type=='NEW_ANNOUNCEMENT')].payload.announcementId")).containsExactly(ann);
        assertThat(values(inbox, "$.items[?(@.type=='NEW_EVENT')].payload.eventId")).containsExactly(ev);
        assertThat(values(inbox, "$.items[?(@.type=='NEW_EVENT')].payload.courseId")).containsExactly(c);
        assertThat(inbox).doesNotContain("Cancelled today").doesNotContain("Camp").doesNotContain("Efe").doesNotContain("Eda");
        // The log records how many were told.
        assertThat(jdbc.queryForObject("select details->>'notified' from activity_log where action = 'ANNOUNCEMENT_CREATED' and target_id = ?::uuid", String.class, ann))
                .isEqualTo("2");
        // Editing and deleting tell nobody.
        ok("PUT", org.owner(), space(c) + "/announcements/" + ann, announcementJson("Cancelled (edit)", "x", null), 200);
        call("DELETE", org.owner(), space(c) + "/announcements/" + ann, null);
        assertThat(count(parent.accountId(), "NEW_ANNOUNCEMENT")).isEqualTo(1);
    }

    @Test
    void theCombinedUpcomingEventsAreSortedWithCourseNamesAndExcludeLeftCourses() throws Exception {
        String c1 = artCourse();
        String c2 = oneToOneCourse();
        String c3 = artCourse();
        Instant now = Instant.now();
        postEvent(c1, "C1 late", now.plus(Duration.ofDays(9)), null);
        postEvent(c2, "C2 early", now.plus(Duration.ofDays(1)), null);
        postEvent(c1, "C1 middle", now.plus(Duration.ofDays(5)), null);
        postEvent(c1, "C1 past", now.minus(Duration.ofDays(2)), now.minus(Duration.ofDays(2)).plusSeconds(60));
        postEvent(c3, "C3 left course", now.plus(Duration.ofDays(2)), null);
        String notMine = artCourse();
        postEvent(notMine, "Not my course", now.plus(Duration.ofDays(3)), null);

        Login parent = plainUser();
        accept(parent, c1, "Aa");
        accept(parent, c1, "Bb"); // two children in the same course: each event once
        accept(parent, c2, "Cc");
        String leftApp = accept(parent, c3, "Dd");
        applicantPost(parent, leftApp, "leave");

        String url = "/api/v1/accounts/" + parent.accountId() + "/events";
        String list = get(parent, url);
        assertThat(titles(list)).containsExactly("C2 early", "C1 middle", "C1 late");
        String name1 = JsonPath.read(get(org.owner(), space(c1)), "$.name");
        String name2 = JsonPath.read(get(org.owner(), space(c2)), "$.name");
        assertThat(values(list, "$.items[*].courseName")).containsExactly(name2, name1, name1);
        assertThat(values(list, "$.items[*].courseId")).containsExactly(c2, c1, c1);
        assertThat(read(list, "$.totalElements")).isEqualTo("3");
        assertThat(titles(get(parent, url + "?size=2&page=1"))).containsExactly("C1 late");
        // From a later moment the early event drops out; an earlier "from" brings the past event in.
        assertThat(titles(get(parent, url + "?from=" + now.plus(Duration.ofDays(3))))).containsExactly("C1 middle", "C1 late");
        assertThat(titles(get(parent, url + "?from=" + now.minus(Duration.ofDays(3))))).contains("C1 past");
        // A stranger sees nothing.
        Login stranger = plainUser();
        assertThat(read(get(stranger, "/api/v1/accounts/" + stranger.accountId() + "/events"), "$.totalElements")).isEqualTo("0");
    }

    @Test
    void anArchivedCourseIsReadOnlyForTheStaffAndStillReadableForMembers() throws Exception {
        String c = artCourse();
        String ann = postAnnouncement(c, "Before archive");
        String ev = postEvent(c, "Last show", Instant.now().plus(Duration.ofDays(2)), null);
        Login m = member(c, "Arch");
        courseAction(org.owner(), org.providerId(), c, "archive", 200);

        String a = space(c) + "/announcements";
        String e = space(c) + "/events";
        Instant start = Instant.now().plus(Duration.ofDays(2));
        assertThat(codeOf("POST", org.owner(), a, announcementJson("New", "x", null), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(codeOf("PUT", org.owner(), a + "/" + ann, announcementJson("Edit", "x", null), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(codeOf("DELETE", org.owner(), a + "/" + ann, null, 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(codeOf("POST", org.staff(), e, toJson(event("New", start, null)), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(codeOf("PUT", org.owner(), e + "/" + ev, toJson(event("Edit", start, null)), 409)).isEqualTo("COURSE_ARCHIVED");
        assertThat(codeOf("DELETE", org.owner(), e + "/" + ev, null, 409)).isEqualTo("COURSE_ARCHIVED");
        // Reading stays: staff, members, the member list.
        assertThat(titles(get(org.owner(), a))).containsExactly("Before archive");
        assertThat(titles(get(org.owner(), e))).containsExactly("Last show");
        assertThat(titles(get(m, mine(m, c) + "/announcements"))).containsExactly("Before archive");
        assertThat(titles(get(m, mine(m, c) + "/events"))).containsExactly("Last show");
        assertThat(read(get(org.owner(), space(c) + "/members"), "$.totalElements")).isEqualTo("1");
        assertThat(count(m.accountId(), "NEW_ANNOUNCEMENT")).isZero();
    }

    @Test
    void anUnpublishedCourseKeepsItsSpace() throws Exception {
        String c = artCourse();
        Login m = member(c, "Draft");
        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        postAnnouncement(c, "Still here");
        assertThat(titles(get(m, mine(m, c) + "/announcements"))).containsExactly("Still here");
    }

    @Test
    void aForeignProviderCannotUseTheSpace() throws Exception {
        String c = artCourse();
        String ann = postAnnouncement(c, "Mine only");
        Org other = org();
        String base = "/api/v1/providers/" + other.providerId() + "/courses/" + c;
        assertThat(codeOf("GET", other.owner(), base + "/announcements", null, 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(codeOf("POST", other.owner(), base + "/announcements", announcementJson("x", "y", null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(codeOf("GET", other.owner(), base + "/announcements/" + ann, null, 404)).isEqualTo("COURSE_NOT_FOUND");
        // Own course, foreign announcement id: 404 and untouched.
        String ownCourse = course(other, "ART", null);
        String ownBase = "/api/v1/providers/" + other.providerId() + "/courses/" + ownCourse;
        assertThat(codeOf("PUT", other.owner(), ownBase + "/announcements/" + ann, announcementJson("Hacked", "y", null), 404)).isEqualTo("ANNOUNCEMENT_NOT_FOUND");
        assertThat(codeOf("DELETE", other.owner(), ownBase + "/announcements/" + ann, null, 404)).isEqualTo("ANNOUNCEMENT_NOT_FOUND");
        assertThat(read(get(org.owner(), space(c) + "/announcements/" + ann), "$.title")).isEqualTo("Mine only");
        // An admin is refused like on the application routes.
        assertThat(codeOf("GET", admin(), space(c) + "/announcements", null, 403)).isEqualTo("FORBIDDEN");
    }

    @Test
    void postingIsRateLimitedPerAccount() throws Exception {
        Org own = org();
        String c = course(own, "ART", null);
        String url = "/api/v1/providers/" + own.providerId() + "/courses/" + c + "/announcements";
        for (int i = 0; i < 60; i++) {
            ok("POST", own.owner(), url, announcementJson("n" + i, "b", null), 201);
        }
        MvcResult limited = call("POST", own.owner(), url, announcementJson("one too many", "b", null));
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotNull();
        // Another account is not affected.
        ok("POST", own.staff(), url, announcementJson("staff post", "b", null), 201);
        assertThat(read(get(own.owner(), url + "?size=1"), "$.totalElements")).isEqualTo("61");
    }

    // ---------------------------------------------------------------- inbox

    @Test
    void theInboxListsMarksAndCountsOnlyMyNotifications() throws Exception {
        String c = artCourse();
        Login m = member(c, "Inbox");
        Login other = member(c, "Other");
        String base = "/api/v1/accounts/" + m.accountId() + "/notifications";
        // The application flow already wrote rows for the member (submitted, accepted).
        int before = Integer.parseInt(read(get(m, base + "/unread-count"), "$.unread"));
        assertThat(before).isEqualTo(count(m.accountId(), "APPLICATION_STATUS"));
        postAnnouncement(c, "One");
        postEvent(c, "Two", Instant.now().plus(Duration.ofDays(1)), null);
        assertThat(read(get(m, base + "/unread-count"), "$.unread")).isEqualTo(String.valueOf(before + 2));

        String list = get(m, base);
        assertThat(values(list, "$.items[*].type")).startsWith("NEW_EVENT", "NEW_ANNOUNCEMENT");
        assertThat(read(list, "$.totalElements")).isEqualTo(String.valueOf(before + 2));
        assertThat(get(m, base + "?unreadOnly=true")).contains("NEW_EVENT");

        String newest = read(list, "$.items[0].id");
        assertThat(read(list, "$.items[0].read")).isEqualTo("false");
        String readOnce = ok("POST", m, base + "/" + newest + "/read", null, 200);
        assertThat(read(readOnce, "$.read")).isEqualTo("true");
        String readTwice = ok("POST", m, base + "/" + newest + "/read", null, 200);
        assertThat(read(readTwice, "$.readAt")).isEqualTo(read(readOnce, "$.readAt"));
        assertThat(read(get(m, base + "/unread-count"), "$.unread")).isEqualTo(String.valueOf(before + 1));
        assertThat(values(get(m, base + "?unreadOnly=true"), "$.items[*].id")).doesNotContain(newest);

        // Someone else's notification id under my own account id, and a random one: 404, nothing changes.
        String othersId = jdbc.queryForObject("select id::text from notification where account_id = ?::uuid limit 1", String.class, other.accountId());
        assertThat(codeOf("POST", m, base + "/" + othersId + "/read", null, 404)).isEqualTo("NOTIFICATION_NOT_FOUND");
        assertThat(codeOf("POST", m, base + "/" + random() + "/read", null, 404)).isEqualTo("NOTIFICATION_NOT_FOUND");
        assertThat(jdbc.queryForObject("select read_at is null from notification where id = ?::uuid", Boolean.class, othersId)).isTrue();

        // Read all: only mine.
        String otherCount = "/api/v1/accounts/" + other.accountId() + "/notifications/unread-count";
        String othersUnread = read(get(other, otherCount), "$.unread");
        assertThat(read(ok("POST", m, base + "/read-all", null, 200), "$.updated")).isEqualTo(String.valueOf(before + 1));
        assertThat(read(get(m, base + "/unread-count"), "$.unread")).isEqualTo("0");
        assertThat(read(get(m, base + "?unreadOnly=true"), "$.totalElements")).isEqualTo("0");
        assertThat(read(get(m, base), "$.totalElements")).isEqualTo(String.valueOf(before + 2));
        assertThat(read(get(other, otherCount), "$.unread")).isEqualTo(othersUnread);
        assertThat(read(ok("POST", m, base + "/read-all", null, 200), "$.updated")).isEqualTo("0");
        // Nobody else's inbox, not even an admin's.
        assertThat(codeOf("GET", other, base, null, 403)).isEqualTo("FORBIDDEN");
        assertThat(codeOf("GET", admin(), base, null, 403)).isEqualTo("FORBIDDEN");
    }

    // ---------------------------------------------------------------- preferences

    private Boolean pref(String json, String type, String channel) {
        List<Boolean> v = JsonPath.read(json, "$.preferences[?(@.type=='" + type + "' && @.channel=='" + channel + "')].enabled");
        assertThat(v).hasSize(1);
        return v.get(0);
    }

    @Test
    void preferencesHaveDefaultsAndAreStoredPerTypeAndChannel() throws Exception {
        Login u = plainUser();
        String url = "/api/v1/accounts/" + u.accountId() + "/notification-preferences";
        String defaults = get(u, url);
        assertThat((List<?>) JsonPath.read(defaults, "$.preferences")).hasSize(16);
        for (String type : List.of("APPLICATION_STATUS", "NEW_APPLICATION", "TRYOUT_INVITE", "NEW_MESSAGE", "NEW_ANNOUNCEMENT", "NEW_EVENT", "DUES_REMINDER")) {
            assertThat(pref(defaults, type, "PUSH")).as(type).isTrue();
            assertThat(pref(defaults, type, "EMAIL")).as(type).isTrue();
        }
        assertThat(pref(defaults, "NEW_COURSE_MATCH", "PUSH")).isFalse();
        assertThat(pref(defaults, "NEW_COURSE_MATCH", "EMAIL")).isFalse();

        String changed = ok("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":false},"
                + "{\"type\":\"NEW_COURSE_MATCH\",\"channel\":\"PUSH\",\"enabled\":true}]}", 200);
        assertThat(pref(changed, "NEW_EVENT", "PUSH")).isFalse();
        assertThat(pref(changed, "NEW_EVENT", "EMAIL")).isTrue();
        assertThat(pref(changed, "NEW_COURSE_MATCH", "PUSH")).isTrue();
        assertThat(pref(changed, "NEW_COURSE_MATCH", "EMAIL")).isFalse();
        assertThat(get(u, url)).isEqualTo(changed);
        // Switch back on: only the listed one changes.
        String back = ok("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":true}]}", 200);
        assertThat(pref(back, "NEW_EVENT", "PUSH")).isTrue();
        assertThat(pref(back, "NEW_COURSE_MATCH", "PUSH")).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from notification_preference where account_id = ?::uuid", Integer.class, u.accountId())).isEqualTo(2);

        // Bad input.
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":true},"
                + "{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":false}]}", 400)).isEqualTo("DUPLICATE_PREFERENCE");
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[]}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\"}]}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[{\"type\":\"NOPE\",\"channel\":\"PUSH\",\"enabled\":true}]}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"SMS\",\"enabled\":true}]}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(codeOf("PUT", u, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":true,\"accountId\":\"" + random() + "\"}]}", 400))
                .isEqualTo("INVALID_REQUEST");
        // Not for someone else's account.
        Login other = plainUser();
        assertThat(codeOf("PUT", other, url, "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":false}]}", 403)).isEqualTo("FORBIDDEN");
        assertThat(codeOf("GET", other, url, null, 403)).isEqualTo("FORBIDDEN");
    }

    @Test
    void applicationEmailsRespectTheEmailSwitchButSecurityMailAndInAppRowsDoNot() throws Exception {
        String c = artCourse();
        Login quiet = plainUser();
        Login normal = plainUser();
        ok("PUT", quiet, "/api/v1/accounts/" + quiet.accountId() + "/notification-preferences",
                "{\"preferences\":[{\"type\":\"APPLICATION_STATUS\",\"channel\":\"EMAIL\",\"enabled\":false},"
                        + "{\"type\":\"TRYOUT_INVITE\",\"channel\":\"EMAIL\",\"enabled\":false}]}", 200);
        // The owner switches the "new application" email off, the staff member keeps it.
        ok("PUT", org.owner(), "/api/v1/accounts/" + org.owner().accountId() + "/notification-preferences",
                "{\"preferences\":[{\"type\":\"NEW_APPLICATION\",\"channel\":\"EMAIL\",\"enabled\":false}]}", 200);
        long ownerBefore = mail.noticeCount(org.owner().email(), Kind.NEW_APPLICATION);
        long staffBefore = mail.noticeCount(org.staff().email(), Kind.NEW_APPLICATION);

        String quietApp = applicationId(submit(quiet, childBody(c, "Quiet", kidName())));
        String normalApp = applicationId(submit(normal, childBody(c, "Normal", kidName())));
        act(org.owner(), org, quietApp, "review");
        act(org.owner(), org, quietApp, "accept");
        act(org.owner(), org, normalApp, "accept");

        assertThat(mail.notices(quiet.email())).isEmpty();
        assertThat(mail.noticeCount(normal.email(), Kind.SUBMITTED)).isEqualTo(1);
        assertThat(mail.noticeCount(normal.email(), Kind.ACCEPTED)).isEqualTo(1);
        assertThat(mail.noticeCount(org.owner().email(), Kind.NEW_APPLICATION)).isEqualTo(ownerBefore);
        assertThat(mail.noticeCount(org.staff().email(), Kind.NEW_APPLICATION)).isEqualTo(staffBefore + 2);
        // The in-app rows are written regardless (submitted, in review, accepted).
        assertThat(count(quiet.accountId(), "APPLICATION_STATUS")).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = 'NEW_APPLICATION'", Integer.class,
                org.owner().accountId())).isGreaterThanOrEqualTo(2);

        // Security mail is never affected: even with every EMAIL switch off a reset code still goes out.
        StringBuilder all = new StringBuilder("{\"preferences\":[");
        String[] types = {"APPLICATION_STATUS", "NEW_APPLICATION", "TRYOUT_INVITE", "NEW_MESSAGE", "NEW_ANNOUNCEMENT", "NEW_EVENT", "NEW_COURSE_MATCH", "DUES_REMINDER"};
        for (int i = 0; i < types.length; i++) {
            all.append(i == 0 ? "" : ",").append("{\"type\":\"").append(types[i]).append("\",\"channel\":\"EMAIL\",\"enabled\":false}");
        }
        ok("PUT", quiet, "/api/v1/accounts/" + quiet.accountId() + "/notification-preferences", all.append("]}").toString(), 200);
        long codes = mail.count(quiet.email(), OneTimeCodePurpose.RESET_PASSWORD);
        mvc.perform(postJson("/api/v1/auth/password-reset/request", json("email", quiet.email()))).andReturn();
        assertThat(mail.count(quiet.email(), OneTimeCodePurpose.RESET_PASSWORD)).isEqualTo(codes + 1);
    }
}
