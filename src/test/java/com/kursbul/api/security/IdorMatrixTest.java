package com.kursbul.api.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.kursbul.api.support.ProviderTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * The IDOR matrix (API step 4): tries to reach other people's data through EVERY endpoint that takes an id, and checks
 * that the answer is a refusal, that the body leaks nothing of the other party, and that the other party's data is
 * unchanged afterwards. Two users (A, B), two providers (P1 with owner1 and a STAFF member, P2 with owner2), each
 * provider with a location, a transit stop, a course, an invitation and a service area.
 *
 * <p>Routes covered (all of them that take an id; the controllers were read to make sure none is missing):
 * <pre>
 * accounts/{accountId}   GET . PUT /profile . GET,PUT /branch-interests . GET /identities . POST /identities/google .
 *                        POST /identities/apple . DELETE /identities/{identityId} . POST /email-verification/confirm .
 *                        POST /email-verification/resend . POST /deletion-code . DELETE . POST /sessions/revoke-all .
 *                        PUT /password . GET /provider
 * providers/{providerId} GET . PUT . POST /deletion-code . DELETE
 *   /members             GET . PUT /{accountId} . DELETE /{accountId}
 *   /invitations         POST . GET . DELETE /{invitationId}
 *   /service-areas       GET . PUT
 *   /locations           GET . POST . GET,PUT,DELETE /{locationId}
 *     /{locationId}/transit-stops   GET . POST . DELETE /{stopId}
 *     /locations/geocode           POST
 *   /courses             GET . POST . GET,PUT,DELETE /{courseId} . POST /{courseId}/publish,unpublish,archive,duplicate .
 *                        PUT /{courseId}/accepting-applications
 *   /applications        GET . GET /{applicationId} . POST /{applicationId}/review,tryout-invitation,accept,reject,remove
 *   /courses/{courseId}/applications   GET
 * accounts/{accountId}/applications   POST . GET . GET /{applicationId} . POST /{applicationId}/withdraw,leave . DELETE /{applicationId}/health-consent
 * accounts/{accountId}/consents       POST (new terms and privacy versions, docs/26)
 * accounts/{accountId}/courses        GET   (step 6: both users have an application, to P1's and P2's course)
 * students (M1, doc 30)  providers/{p}/students GET,POST . ?courseId= GET . /counts GET . /{student} GET,PUT,DELETE . /{student}/status POST . /{student}/enrolments POST . /{student}/enrolments/{enrolment}/end POST . /{student}/enrolments/{enrolment} PUT
 * attendance (M3, doc 32)  providers/{p}/courses/{course}/attendance/roster GET . /attendance GET,POST . /attendance/{session} GET,PUT,DELETE . /attendance/export GET . /attendance/summary GET . providers/{p}/students/{student}/attendance GET . providers/{p}/attendance/export GET
 * dues (M4, doc 33)  providers/{p}/courses/{course}/dues GET,POST . /dues/bulk POST . /dues/multi-period POST . /dues/students GET . /dues/{dues} GET,PUT . /dues/{dues}/cancel POST . /dues/export GET . providers/{p}/dues/export GET . /dues/totals GET . /dues/status GET . /dues/reminder GET,PUT,DELETE . /students/{student}/dues GET
 * equipment (M5 + M2, doc 34)  providers/{p}/equipment GET,POST . /{item} GET,PUT,DELETE . /{item}/increase,adjustments POST . /{item}/history GET . /{item}/loans GET,POST . /{item}/loans/course POST . /{item}/loans/{loan}/return POST . /overdue GET . /export GET . /import/template GET . /import/check POST (multipart) . /import/confirm POST . providers/{p}/students/{student}/equipment GET
 * course joins (M6, doc 31)  providers/{p}/courses/{course}/join-code GET,PUT . /join-code/renew POST . providers/{p}/course-joins GET . ?courseId= GET . /count GET (+ ?courseId=) . /{join} GET . /{join}/accept,reject POST .
 *                        accounts/{a}/course-joins POST,GET . /lookup POST . /{join} GET . /{join}/withdraw POST
 * course space (step 7)  providers/{p}/courses/{course}/announcements GET,POST . /{ann} GET,PUT,DELETE . /events GET,POST . /{evt} GET,PUT,DELETE . /members GET
 *                        accounts/{a}/courses/{course}/announcements GET . /{ann} GET . /{ann}/read POST . /events GET . /{evt} GET . /{evt}/read POST . accounts/{a}/events GET .
 *                        accounts/{a}/notifications GET . /unread-count GET . /{notif}/read POST . /read-all POST . accounts/{a}/notification-preferences GET,PUT
 * chat and reports (step 8)  accounts/{a}/conversations POST,GET . /{conv} GET . /{conv}/messages GET,POST . /{conv}/read,block,unblock POST . accounts/{a}/reports POST,GET .
 *                        providers/{p}/conversations GET . /{conv} GET . /{conv}/messages GET,POST . /{conv}/read,block,unblock POST . providers/{p}/applications/{app}/conversation POST
 * account settings (KVKK step)  accounts/{a}/sessions GET . /sessions/{sessionId} DELETE . /email-change/code POST . /email-change POST .
 *                        /email-change/confirm POST . /blocks GET . /data-export GET
 * saved courses       accounts/{a}/saved-courses GET . /ids GET . /{courseId} PUT,DELETE
 * exports (step 9c)     providers/{p}/courses/{course}/exports/applicants.xlsx GET . providers/{p}/exports/stats.xlsx GET . providers/{p}/exports/summary.pdf GET
 * membership (step 10)   providers/{p}/membership GET (any manager) . providers/{p}/membership/apple, /google POST (owner only). POST store/apple/notifications and store/google/notifications are public
 * admin panel step       admin/applications/{app} GET . admin/accounts/{a} PATCH,DELETE . admin/providers/{p} PATCH,DELETE . admin/providers/{p}/locations/{loc} PATCH .
 *                        admin/courses/{course} PATCH,DELETE . admin/providers/{p}/membership/plan POST (admins only; every admin route is also in AdminAccessMatrixTest)
 * sponsor promotions (doc 28)  admin/promotions/{promotion} GET,PUT,DELETE . admin/promotions/{promotion}/end POST (admins only, in the admin panel test below; GET /promotions and GET,POST /admin/promotions take no id)
 * provider-invitations/accept (a token, no id) and POST /providers (no id) are only checked for "401 without a token".
 * The reference data has no owner and is public since 2026-12-05 (doc 14): checked for "200 / 404 without a token".
 * GET /legal/versions has no owner either and is public (docs/26): checked for "200 without a token".
 * POST /auth/apple/handoff and POST /auth/apple/android-callback (Apple sign-in on Android, docs/13) are public: no owner, checked for "reachable without a token".
 * </pre>
 * What is checked:
 * <ol>
 *   <li>User A on B's account id: 403 {@code FORBIDDEN} on every account route; an admin may only read; B is unchanged.</li>
 *   <li>A deleting B's identity id through A's own URL: 404.</li>
 *   <li>owner1, STAFF of P1 and user A on P2's provider id (and owner2 on P1's): 403 on every provider route; unchanged.</li>
 *   <li>owner1 with P1's id in the path and P2's child id (location, stop, invitation, member, course): 404; P2 unchanged.</li>
 *   <li>A location id of P2 in the body of a P1 course (create and update): 400, nothing attached.</li>
 *   <li>STAFF of P1 on owner-only actions (team, deleting the provider, the membership purchase): 403 {@code OWNER_ONLY}. Read routes still work (so the matrix is not vacuous).</li>
 *   <li>No token: 401 on every route.</li>
 * </ol>
 * Everything runs against one shared fixture: every check here is a refusal, so the fixture never changes (a hole would
 * show as a changed snapshot or a wrong status).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IdorMatrixTest extends ProviderTestBase {

    // ---------------------------------------------------------------- fixture

    /** One provider with its owner and children. */
    private record Prov(Login owner, String id, String locationId, String location2Id, String stopId, String invitationId,
                        String courseId, Set<String> markers, String applicationId) {
    }

    private Login userA;
    private Login userB;
    private Login admin;
    private Login staff1;
    private Prov p1;
    private Prov p2;
    private String bIdentityId;
    private String aIdentityId;
    private int branchId;
    private int districtId;

    private static final String B_LAST_NAME = "BeeSecretLastName";
    private static final String B_PHONE = "+905559998877";

    @BeforeEach
    void fixture() throws Exception {
        if (userA != null) {
            return;
        }
        userA = plainUser();
        userB = plainUser();
        admin = admin();
        branchId = jdbc.queryForObject("select b.id from branch b join branch_category c on c.id = b.category_id where c.type = 'SPORTS' and b.active order by b.id limit 1", Integer.class);
        districtId = districtId(34, 0);
        int city = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, districtId);

        MvcResult prof = mvc.perform(authed(putJson("/api/v1/accounts/" + userB.accountId() + "/profile",
                "{\"firstName\":\"Bee\",\"lastName\":\"" + B_LAST_NAME + "\",\"phone\":\"0555 999 88 77\",\"homeCityId\":" + city
                        + ",\"homeDistrictId\":" + districtId + "}"), userB.token())).andReturn();
        assertThat(prof.getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(authed(putJson("/api/v1/accounts/" + userB.accountId() + "/branch-interests", "{\"branchIds\":[" + branchId + "]}"),
                userB.token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        bIdentityId = identityOf(userB);
        aIdentityId = identityOf(userA);

        Login owner1 = manager();
        Login owner2 = manager();
        staff1 = manager();
        p1 = provider(owner1, "P1", true);
        p2 = provider(owner2, "P2", false);
        addMember(p1.id(), staff1.accountId(), "STAFF");
        // User A applied to P1's course, user B to P2's (an application is the data of the account that made it and of the course's provider).
        p1 = withApplication(p1, userA, "Ay");
        p2 = withApplication(p2, userB, "Bee");
    }

    private String identityOf(Login who) throws Exception {
        String body = mvc.perform(authed(getReq("/api/v1/accounts/" + who.accountId() + "/identities"), who.token())).andReturn().getResponse().getContentAsString();
        return read(body, "$[0].id");
    }

    private Prov provider(Login owner, String tag, boolean secondLocation) throws Exception {
        String t = tag + "-" + UUID.randomUUID().toString().substring(0, 8);
        String name = "Secret-" + t + "-Club";
        String providerId = read(created(owner, "/api/v1/providers", providerBody("CLUB", name)), "$.id");
        String base = "/api/v1/providers/" + providerId;
        String label = "HALL-" + t;
        String address = "ADDR-" + t;
        String locBody = locationBody(districtId, 40.99, 29.03, true, ALL_ANSWERS, null).replace("Main hall", label).replace("Test Sokak 1", address);
        String loc = read(created(owner, base + "/locations", locBody), "$.id");
        String loc2 = null;
        if (secondLocation) {
            loc2 = read(created(owner, base + "/locations", locationBody(districtId, 40.98, 29.02, false, ALL_ANSWERS, null)), "$.id");
        }
        String stopName = "STOP-" + t;
        String stop = read(created(owner, base + "/locations/" + loc + "/transit-stops", "{\"stopName\":\"" + stopName + "\",\"mode\":\"BUS\"}"), "$.id");
        String inviteEmail = "invitee-" + t.toLowerCase() + "@example.test";
        String inv = read(created(owner, base + "/invitations", "{\"email\":\"" + inviteEmail + "\",\"role\":\"STAFF\"}"), "$.id");
        String courseName = "COURSE-" + t;
        String course = read(created(owner, base + "/courses", courseBody(courseName, null)), "$.id");
        MvcResult areas = mvc.perform(authed(putJson(base + "/service-areas", "{\"districtIds\":[" + districtId + "]}"), owner.token())).andReturn();
        assertThat(areas.getResponse().getStatus()).isEqualTo(200);
        return new Prov(owner, providerId, loc, loc2, stop, inv, course, Set.of(name, label, address, stopName, inviteEmail, courseName, owner.email()), null);
    }

    /** Publishes the provider's course, lets the user apply to it (a child, with guardian and health data) and adds what that application holds to the markers. */
    private Prov withApplication(Prov p, Login applicant, String tag) throws Exception {
        MvcResult pub = postAs(p.owner(), "/api/v1/providers/" + p.id() + "/courses/" + p.courseId() + "/publish", "");
        assertThat(pub.getResponse().getStatus()).as(pub.getResponse().getContentAsString()).isEqualTo(200);
        String first = tag + "firstsecret";
        String last = tag + "lastsecret";
        String guardian = tag + "guardiansecret";
        String support = tag + "SupportSecretText";
        String note = tag + "NoteSecretText";
        String body = applicationJson(p.courseId(), first, last, guardian, support, note);
        MvcResult r = postAs(applicant, "/api/v1/accounts/" + applicant.accountId() + "/applications", body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        Set<String> markers = new java.util.HashSet<>(p.markers());
        markers.addAll(Set.of(first, last, guardian, support, note));
        return new Prov(p.owner(), p.id(), p.locationId(), p.location2Id(), p.stopId(), p.invitationId(), p.courseId(), markers,
                read(r.getResponse().getContentAsString(), "$.id"));
    }

    /** A valid application to a SPORTS course (the fixture's courses are sports): 10-year-old child, guardian, health block, consents. */
    private static String applicationJson(String courseId, String first, String last, String guardianLast, String support, String note) {
        return "{\"courseId\":\"" + courseId + "\",\"applicant\":{\"firstName\":\"" + first + "\",\"lastName\":\"" + last
                + "\",\"birthDate\":\"" + java.time.LocalDate.now().minusYears(10).minusDays(40) + "\",\"gender\":\"FEMALE\"},\"relationship\":\"CHILD\","
                + "\"guardian\":{\"firstName\":\"Gfirst\",\"lastName\":\"" + guardianLast + "\",\"phone\":\"0532 123 45 67\",\"relationship\":\"MOTHER\"},"
                + "\"notes\":\"" + note + "\",\"health\":{\"heightCm\":140,\"weightKg\":35.5,\"hasSupportNeeds\":true,\"supportNeedsText\":\"" + support + "\"},"
                + "\"consents\":{\"privacyNoticeVersion\":\"2026-12-01\",\"healthConsentVersion\":\"2026-12-01\",\"guardianVersion\":\"2026-12-01\",\"guardianConsent\":true,\"healthDataConsent\":true}}";
    }

    private String created(Login who, String url, String body) throws Exception {
        MvcResult r = postAs(who, url, body);
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(201);
        return r.getResponse().getContentAsString();
    }

    private String courseBody(String name, String venueLocationId) {
        return "{" + (venueLocationId == null ? "\"locationMode\":\"ONLINE\"" : "\"locationMode\":\"VENUE\",\"locationId\":\"" + venueLocationId + "\"")
                + ",\"type\":\"SPORTS\",\"lessonFormat\":\"GROUP\",\"name\":\"" + name + "\",\"branchId\":" + branchId
                + ",\"gender\":\"ALL\",\"ageMin\":8,\"ageMax\":12,\"disabilityApproach\":\"STANDARD\",\"periodType\":\"ALL_YEAR\","
                + "\"scheduleSlots\":[{\"dayOfWeek\":1,\"startTime\":\"17:00\",\"endTime\":\"18:30\"}],\"free\":true,"
                + "\"equipmentNeeded\":false,\"hasOtherFees\":false}";
    }

    private static String withVersion(String json) {
        return json.replaceFirst("\\{", "{\"version\":0,");
    }

    // ---------------------------------------------------------------- routes

    /** One route. {@code child} is true when the path holds an id below the provider (location, stop, invitation, member, course). */
    private record Route(String name, String method, String path, String body, boolean child) {
        Route(String name, String method, String path, String body) {
            this(name, method, path, body, false);
        }
    }

    private List<Route> accountRoutes() {
        String a = "/api/v1/accounts/{a}";
        return List.of(
                new Route("GET account", "GET", a, null),
                new Route("PUT profile", "PUT", a + "/profile", "{\"firstName\":\"Hacked\",\"lastName\":\"Name\"}"),
                new Route("GET branch-interests", "GET", a + "/branch-interests", null),
                new Route("PUT branch-interests", "PUT", a + "/branch-interests", "{\"branchIds\":[]}"),
                new Route("GET identities", "GET", a + "/identities", null),
                new Route("POST identities/google", "POST", a + "/identities/google", "{\"idToken\":\"x\"}"),
                new Route("POST identities/apple", "POST", a + "/identities/apple", "{\"identityToken\":\"x\",\"rawNonce\":\"y\"}"),
                new Route("DELETE identity", "DELETE", a + "/identities/{ident}", null),
                new Route("POST email-verification/confirm", "POST", a + "/email-verification/confirm", "{\"code\":\"123456\"}"),
                new Route("POST email-verification/resend", "POST", a + "/email-verification/resend", null),
                new Route("POST deletion-code", "POST", a + "/deletion-code", null),
                new Route("DELETE account", "DELETE", a, "{\"password\":\"" + PASSWORD + "\"}"),
                new Route("POST sessions/revoke-all", "POST", a + "/sessions/revoke-all", null),
                new Route("PUT password", "PUT", a + "/password", "{\"currentPassword\":\"" + PASSWORD + "\",\"newPassword\":\"Hijacked99xyz\"}"),
                new Route("GET account/provider", "GET", a + "/provider", null),
                new Route("POST application", "POST", a + "/applications", applicationJson(p2.courseId(), "Intruderfirst", "Intruderlast", "Intruderguardian", "x", "y")),
                new Route("GET applications", "GET", a + "/applications", null),
                new Route("GET application", "GET", a + "/applications/{app}", null),
                new Route("POST application/withdraw", "POST", a + "/applications/{app}/withdraw", null),
                new Route("POST application/leave", "POST", a + "/applications/{app}/leave", null),
                new Route("DELETE application/health-consent", "DELETE", a + "/applications/{app}/health-consent", null),
                new Route("POST consents", "POST", a + "/consents", "{\"termsVersion\":\"2026-12-01\",\"privacyVersion\":\"2026-12-01\"}"),
                new Route("GET my courses", "GET", a + "/courses", null),
                // Admin two-factor (docs 13, 23): the admin's own account only, an admin on another account is refused too.
                new Route("GET two-factor", "GET", a + "/two-factor", null),
                new Route("POST two-factor/enrolment", "POST", a + "/two-factor/enrolment", null),
                new Route("POST two-factor/confirm", "POST", a + "/two-factor/confirm", "{\"code\":\"123456\"}"));
    }

    /** Routes an admin may call on someone else's account (read only). */
    private static final Set<String> ADMIN_READS = Set.of("GET account", "GET branch-interests", "GET account/provider");

    private List<Route> providerRoutes() {
        String p = "/api/v1/providers/{p}";
        return List.of(
                new Route("GET provider", "GET", p, null),
                new Route("PUT provider", "PUT", p, withVersion(providerBody("CLUB", "Hijacked Name"))),
                new Route("POST provider/deletion-code", "POST", p + "/deletion-code", null),
                new Route("DELETE provider", "DELETE", p, "{\"password\":\"" + PASSWORD + "\"}"),
                new Route("GET members", "GET", p + "/members", null),
                new Route("PUT member", "PUT", p + "/members/{m}", "{\"role\":\"STAFF\"}", true),
                new Route("DELETE member", "DELETE", p + "/members/{m}", null, true),
                new Route("POST invitation", "POST", p + "/invitations", "{\"email\":\"intruder@example.test\",\"role\":\"OWNER\"}"),
                new Route("GET invitations", "GET", p + "/invitations", null),
                new Route("DELETE invitation", "DELETE", p + "/invitations/{inv}", null, true),
                new Route("GET service-areas", "GET", p + "/service-areas", null),
                new Route("PUT service-areas", "PUT", p + "/service-areas", "{\"districtIds\":[]}"),
                new Route("GET locations", "GET", p + "/locations", null),
                new Route("POST location", "POST", p + "/locations", locationBody(districtId, 41, 29, false, ALL_ANSWERS, null)),
                new Route("GET location", "GET", p + "/locations/{loc}", null, true),
                new Route("PUT location", "PUT", p + "/locations/{loc}", locationBody(districtId, 41, 29, false, ALL_ANSWERS, 0), true),
                new Route("DELETE location", "DELETE", p + "/locations/{loc}", null, true),
                new Route("POST geocode", "POST", p + "/locations/geocode", "{\"addressLine\":\"Intruder Sokak 1\",\"neighborhoodId\":" + anyNeighborhoodIn(districtId) + "}"),
                new Route("GET transit-stops", "GET", p + "/locations/{loc}/transit-stops", null, true),
                new Route("POST transit-stop", "POST", p + "/locations/{loc}/transit-stops", "{\"stopName\":\"Intruder stop\",\"mode\":\"BUS\"}", true),
                new Route("DELETE transit-stop", "DELETE", p + "/locations/{loc}/transit-stops/{stop}", null, true),
                new Route("GET courses", "GET", p + "/courses", null),
                new Route("GET courses/counts", "GET", p + "/courses/counts", null),
                new Route("POST course", "POST", p + "/courses", courseBody("Intruder course", null)),
                new Route("GET course", "GET", p + "/courses/{course}", null, true),
                new Route("PUT course", "PUT", p + "/courses/{course}", withVersion(courseBody("Hijacked course", null)), true),
                new Route("DELETE course", "DELETE", p + "/courses/{course}", null, true),
                new Route("POST course/publish", "POST", p + "/courses/{course}/publish", null, true),
                new Route("POST course/unpublish", "POST", p + "/courses/{course}/unpublish", null, true),
                new Route("POST course/archive", "POST", p + "/courses/{course}/archive", null, true),
                new Route("POST course/duplicate", "POST", p + "/courses/{course}/duplicate", null, true),
                new Route("PUT course/accepting-applications", "PUT", p + "/courses/{course}/accepting-applications",
                        "{\"accepting\":true,\"version\":0}", true),
                new Route("GET applications", "GET", p + "/applications", null),
                new Route("GET course applications", "GET", p + "/courses/{course}/applications", null, true),
                new Route("GET application", "GET", p + "/applications/{app}", null, true),
                new Route("POST application/review", "POST", p + "/applications/{app}/review", "{\"version\":0}", true),
                new Route("POST application/tryout-invitation", "POST", p + "/applications/{app}/tryout-invitation",
                        "{\"version\":0,\"tryoutAt\":\"2099-01-01T10:00:00Z\",\"tryoutPlace\":\"Intruder hall\"}", true),
                new Route("POST application/accept", "POST", p + "/applications/{app}/accept", "{\"version\":0}", true),
                new Route("POST application/reject", "POST", p + "/applications/{app}/reject", "{\"version\":0}", true),
                new Route("POST application/remove", "POST", p + "/applications/{app}/remove", "{\"version\":0}", true),
                new Route("GET stats overview", "GET", p + "/stats/overview", null),
                new Route("GET stats funnel", "GET", p + "/stats/funnel", null),
                new Route("GET stats applications", "GET", p + "/stats/applications", null),
                new Route("GET stats who-applies", "GET", p + "/stats/who-applies", null),
                new Route("GET stats demand", "GET", p + "/stats/demand", null),
                new Route("GET stats overview of a course", "GET", p + "/stats/overview?courseId={course}", null, true),
                new Route("GET stats funnel of a course", "GET", p + "/stats/funnel?courseId={course}", null, true),
                new Route("GET stats applications of a course", "GET", p + "/stats/applications?courseId={course}", null, true),
                new Route("GET stats who-applies of a course", "GET", p + "/stats/who-applies?courseId={course}", null, true),
                new Route("GET activity", "GET", p + "/activity", null),
                new Route("GET activity of a target", "GET", p + "/activity?targetId={course}", null, true),
                new Route("GET export applicants", "GET", p + "/courses/{course}/exports/applicants.xlsx?acknowledgeKvkk=true&includeHealth=true", null, true),
                new Route("GET export stats", "GET", p + "/exports/stats.xlsx", null),
                new Route("GET export summary", "GET", p + "/exports/summary.pdf", null),
                new Route("GET membership", "GET", p + "/membership", null),
                new Route("POST membership/apple", "POST", p + "/membership/apple", "{\"signedTransaction\":\"a.b.c\"}"),
                new Route("POST membership/google", "POST", p + "/membership/google", "{\"purchaseToken\":\"abc\"}"));
    }

    private static String fill(String path, String providerId, Prov children, String memberAccountId) {
        return path.replace("{p}", providerId)
                .replace("{loc}", children.locationId())
                .replace("{stop}", children.stopId())
                .replace("{inv}", children.invitationId())
                .replace("{course}", children.courseId())
                .replace("{app}", String.valueOf(children.applicationId()))
                .replace("{m}", memberAccountId);
    }

    private MvcResult send(String token, String method, String url, String body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(b).andReturn();
    }

    /** Sends the request and records a problem when the status, the error code or the leak check is wrong. */
    private void expect(List<String> problems, String who, Route r, String url, String token, int status, String code, Set<String> secrets) throws Exception {
        MvcResult res = send(token, r.method(), url, r.body());
        String body = res.getResponse().getContentAsString();
        String label = who + " -> " + r.name() + " " + r.method() + " " + url;
        if (res.getResponse().getStatus() != status) {
            problems.add(label + ": expected " + status + " but got " + res.getResponse().getStatus() + " " + body);
        } else if (code != null && !body.contains("\"code\":\"" + code + "\"")) {
            problems.add(label + ": expected code " + code + " but got " + body);
        }
        for (String secret : secrets) {
            if (body.contains(secret)) {
                problems.add(label + ": the answer leaks " + secret);
            }
        }
    }

    // ---------------------------------------------------------------- snapshots

    private String accountSnapshot(Login who) {
        String id = who.accountId();
        return jdbc.queryForObject("select to_jsonb(a)::text from account a where id = ?::uuid", String.class, id)
                + agg("select string_agg(to_jsonb(i)::text, '|' order by i.id) from auth_identity i where account_id = ?::uuid", id)
                + agg("select string_agg(branch_id::text, ',' order by branch_id) from account_branch_interest where account_id = ?::uuid", id)
                + agg("select count(*)::text from refresh_token where account_id = ?::uuid and revoked_at is null", id)
                + agg("select count(*)::text from one_time_code where account_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(a)::text, '|' order by a.id) from application a where account_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(h)::text, '|' order by h.application_id) from application_health h join application a on a.id = h.application_id where a.account_id = ?::uuid", id)
                + agg("select string_agg(c.consent_type, ',' order by c.id) from consent_record c where c.account_id = ?::uuid", id);
    }

    private String providerSnapshot(Prov p) {
        String id = p.id();
        return agg("select to_jsonb(p)::text from provider p where id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(l)::text, '|' order by l.id) from location l where provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(s)::text, '|' order by s.id) from location_transit_stop s join location l on l.id = s.location_id where l.provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(c)::text, '|' order by c.id) from course c where provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(i)::text, '|' order by i.id) from provider_invitation i where provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(m)::text, '|' order by m.account_id) from provider_member m where provider_id = ?::uuid", id)
                + agg("select string_agg(district_id::text, ',' order by district_id) from provider_service_area where provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(a)::text, '|' order by a.id) from application a join course c on c.id = a.course_id where c.provider_id = ?::uuid", id)
                + agg("select string_agg(to_jsonb(h)::text, '|' order by h.application_id) from application_health h join application a on a.id = h.application_id join course c on c.id = a.course_id where c.provider_id = ?::uuid", id);
    }

    private String agg(String sql, String id) {
        return String.valueOf(jdbc.queryForObject(sql, String.class, id));
    }

    // ---------------------------------------------------------------- 1. accounts

    @Test
    void userAOnUserBsAccountIdIsRefusedOnEveryAccountRoute() throws Exception {
        String before = accountSnapshot(userB);
        List<String> problems = new ArrayList<>();
        Set<String> secrets = new java.util.HashSet<>(Set.of(userB.email(), B_LAST_NAME, B_PHONE));
        secrets.addAll(p2.markers());
        for (Route r : accountRoutes()) {
            String url = r.path().replace("{a}", userB.accountId()).replace("{ident}", bIdentityId).replace("{app}", p2.applicationId());
            expect(problems, "userA", r, url, userA.token(), 403, "FORBIDDEN", secrets);
        }
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
        // B can still log in with the old password and the old token still works.
        assertThat(login(userB.email(), PASSWORD).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(userB.token(), "GET", "/api/v1/accounts/" + userB.accountId(), null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void anAdminMayOnlyReadSomeoneElsesAccount() throws Exception {
        String before = accountSnapshot(userB);
        List<String> problems = new ArrayList<>();
        for (Route r : accountRoutes()) {
            String url = r.path().replace("{a}", userB.accountId()).replace("{ident}", bIdentityId).replace("{app}", p2.applicationId());
            if (ADMIN_READS.contains(r.name())) {
                MvcResult res = send(admin.token(), r.method(), url, r.body());
                // GET account/provider answers 404 NO_PROVIDER for an account without a provider: allowed, not a refusal.
                if (res.getResponse().getStatus() != 200 && res.getResponse().getStatus() != 404) {
                    problems.add("admin -> " + r.name() + ": expected 200 but got " + res.getResponse().getStatus());
                }
            } else {
                expect(problems, "admin", r, url, admin.token(), 403, "FORBIDDEN", Set.of());
            }
        }
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
    }

    @Test
    void deletingAnotherAccountsIdentityThroughMyOwnUrlIs404() throws Exception {
        String before = accountSnapshot(userB);
        MvcResult r = send(userA.token(), "DELETE", "/api/v1/accounts/" + userA.accountId() + "/identities/" + bIdentityId, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
        assertThat(r.getResponse().getContentAsString()).doesNotContain(userB.email());
        assertThat(accountSnapshot(userB)).isEqualTo(before);
        // A random id answers the same way (no existence leak).
        MvcResult random = send(userA.token(), "DELETE", "/api/v1/accounts/" + userA.accountId() + "/identities/" + UUID.randomUUID(), null);
        assertThat(random.getResponse().getStatus()).isEqualTo(404);
        assertThat(aIdentityId).isNotEqualTo(bIdentityId);
    }

    // ---------------------------------------------------------------- 2. providers: foreign provider id

    @Test
    void outsidersOnAForeignProviderIdAreRefusedOnEveryProviderRoute() throws Exception {
        String before2 = providerSnapshot(p2);
        String before1 = providerSnapshot(p1);
        List<String> problems = new ArrayList<>();
        // owner1, STAFF of P1 and a plain user on P2, and owner2 on P1.
        for (Route r : providerRoutes()) {
            expect(problems, "owner1", r, fill(r.path(), p2.id(), p2, p2.owner().accountId()), p1.owner().token(), 403, "FORBIDDEN", p2.markers());
            expect(problems, "staff1", r, fill(r.path(), p2.id(), p2, p2.owner().accountId()), staff1.token(), 403, "FORBIDDEN", p2.markers());
            expect(problems, "userA", r, fill(r.path(), p2.id(), p2, p2.owner().accountId()), userA.token(), 403, "FORBIDDEN", p2.markers());
            expect(problems, "owner2", r, fill(r.path(), p1.id(), p1, p1.owner().accountId()), p2.owner().token(), 403, "FORBIDDEN", p1.markers());
        }
        assertThat(problems).isEmpty();
        assertThat(providerSnapshot(p2)).isEqualTo(before2);
        assertThat(providerSnapshot(p1)).isEqualTo(before1);
    }

    @Test
    void aRandomProviderIdAnswersLikeAForeignOne() throws Exception {
        List<String> problems = new ArrayList<>();
        Prov ghost = new Prov(p1.owner(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), null,
                UUID.randomUUID().toString(), UUID.randomUUID().toString(), UUID.randomUUID().toString(), Set.of(), UUID.randomUUID().toString());
        for (Route r : providerRoutes()) {
            expect(problems, "owner1 (random id)", r, fill(r.path(), ghost.id(), ghost, UUID.randomUUID().toString()), p1.owner().token(), 403, "FORBIDDEN", Set.of());
        }
        assertThat(problems).isEmpty();
    }

    // ---------------------------------------------------------------- 3. providers: own provider id, foreign child id

    @Test
    void myProviderIdWithAForeignChildIdIs404AndTheForeignRecordIsUntouched() throws Exception {
        String before2 = providerSnapshot(p2);
        String before1 = providerSnapshot(p1);
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : providerRoutes()) {
            if (!r.child()) {
                continue;
            }
            // P1 in the path, P2's location / stop / invitation / course / member id.
            expect(problems, "owner1", r, fill(r.path(), p1.id(), p2, p2.owner().accountId()), p1.owner().token(), 404, null, p2.markers());
            checked++;
        }
        assertThat(checked).isEqualTo(30);
        assertThat(problems).isEmpty();
        assertThat(providerSnapshot(p2)).isEqualTo(before2);
        assertThat(providerSnapshot(p1)).isEqualTo(before1);
    }

    @Test
    void aTransitStopOfAnotherLocationOfTheSameProviderIs404() throws Exception {
        String before = providerSnapshot(p1);
        // P1's second location with the stop of P1's first location.
        MvcResult r = send(p1.owner().token(), "DELETE",
                "/api/v1/providers/" + p1.id() + "/locations/" + p1.location2Id() + "/transit-stops/" + p1.stopId(), null);
        assertThat(r.getResponse().getStatus()).isEqualTo(404);
        assertThat(providerSnapshot(p1)).isEqualTo(before);
    }

    // ---------------------------------------------------------------- 4. ids in bodies

    @Test
    void aForeignLocationIdInACourseBodyIsRefusedAndNotAttached() throws Exception {
        String base = "/api/v1/providers/" + p1.id() + "/courses";
        int coursesBefore = jdbc.queryForObject("select count(*) from course where provider_id = ?::uuid", Integer.class, p1.id());
        String before2 = providerSnapshot(p2);

        MvcResult create = send(p1.owner().token(), "POST", base, courseBody("Steals a location", p2.locationId()));
        assertThat(create.getResponse().getStatus()).isEqualTo(400);
        assertThat(create.getResponse().getContentAsString()).contains("UNKNOWN_LOCATION").doesNotContain(p2.locationId());
        assertThat(jdbc.queryForObject("select count(*) from course where provider_id = ?::uuid", Integer.class, p1.id())).isEqualTo(coursesBefore);

        MvcResult update = send(p1.owner().token(), "PUT", base + "/" + p1.courseId(), courseBody("Steals a location", p2.locationId()).replaceFirst("\\{", "{\"version\":" + jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, p1.courseId()) + ","));
        assertThat(update.getResponse().getStatus()).isEqualTo(400);
        assertThat(update.getResponse().getContentAsString()).contains("UNKNOWN_LOCATION");
        assertThat(jdbc.queryForObject("select count(*) from course where location_id = ?::uuid", Integer.class, p2.locationId())).isZero();
        assertThat(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, p1.courseId())).startsWith("COURSE-P1");
        assertThat(providerSnapshot(p2)).isEqualTo(before2);

        // Own location works (control), so the refusal above is about the foreign id, not the body.
        MvcResult own = send(p1.owner().token(), "POST", base, courseBody("Own venue", p1.locationId()));
        assertThat(own.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void aProviderIdInABodyIsAnUnknownField() throws Exception {
        MvcResult r = send(p1.owner().token(), "POST", "/api/v1/providers/" + p1.id() + "/courses",
                courseBody("Mass assignment", null).replaceFirst("\\{", "{\"providerId\":\"" + p2.id() + "\","));
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from course where provider_id = ?::uuid and name = 'Mass assignment'", Integer.class, p2.id())).isZero();
    }

    // ---------------------------------------------------------------- 5. STAFF

    @Test
    void staffCannotDoOwnerOnlyActionsButCanRead() throws Exception {
        // Opening an application marks it seen once (V26); mark them first so the legitimate staff reads below leave the snapshot unchanged.
        jdbc.update("update application set provider_seen_at = now() where provider_seen_at is null and course_id in (select id from course where provider_id = ?::uuid)", p1.id());
        String before = providerSnapshot(p1);
        List<String> problems = new ArrayList<>();
        // Since 2026-12-06 STAFF may edit the provider, its locations, transit stops and service areas (so "PUT provider", "PUT service-areas",
        // the location, transit-stop, geocode and suggestion routes are no longer owner-only; the staff tests of the provider and location
        // classes cover them). Still owner-only: the team, deleting the provider and the membership purchase.
        Set<String> ownerOnly = Set.of("POST provider/deletion-code", "DELETE provider", "GET members", "PUT member", "DELETE member",
                "POST invitation", "GET invitations", "DELETE invitation", "POST membership/apple");
        Set<String> staffReads = Set.of("GET provider", "GET service-areas", "GET locations", "GET location", "GET transit-stops", "GET courses", "GET course",
                "GET applications", "GET course applications", "GET application", "GET export applicants", "GET export stats", "GET export summary",
                "GET membership");
        int refused = 0;
        int read = 0;
        for (Route r : providerRoutes()) {
            // The member routes name the owner (not the caller), so "leaving" is not what is tested.
            String url = fill(r.path(), p1.id(), p1, p1.owner().accountId());
            if (ownerOnly.contains(r.name())) {
                expect(problems, "staff1", r, url, staff1.token(), 403, "OWNER_ONLY", p2.markers());
                refused++;
            } else if (staffReads.contains(r.name())) {
                MvcResult res = send(staff1.token(), r.method(), url, r.body());
                if (res.getResponse().getStatus() != 200) {
                    problems.add("staff1 -> " + r.name() + ": expected 200 but got " + res.getResponse().getStatus() + " " + res.getResponse().getContentAsString());
                }
                read++;
            }
        }
        assertThat(refused).isEqualTo(ownerOnly.size());
        assertThat(read).isEqualTo(staffReads.size());
        assertThat(problems).isEmpty();
        assertThat(providerSnapshot(p1)).isEqualTo(before);
    }

    @Test
    void ownersCanReadTheirOwnData() throws Exception {
        // Positive control: the same routes with the right ids are not refused, so the matrix above is not vacuous.
        List<String> problems = new ArrayList<>();
        for (Route r : providerRoutes()) {
            if (r.method().equals("GET")) {
                MvcResult res = send(p1.owner().token(), "GET", fill(r.path(), p1.id(), p1, p1.owner().accountId()), null);
                if (res.getResponse().getStatus() != 200) {
                    problems.add("owner1 -> " + r.name() + ": expected 200 but got " + res.getResponse().getStatus());
                }
            }
        }
        for (Route r : accountRoutes()) {
            // The two-factor status is for admins only: a normal user is 403 on his own account too.
            if (r.method().equals("GET") && !r.name().equals("GET account/provider") && !r.name().startsWith("GET two-factor")) {
                MvcResult res = send(userB.token(), "GET", r.path().replace("{a}", userB.accountId()).replace("{app}", p2.applicationId()), null);
                if (res.getResponse().getStatus() != 200) {
                    problems.add("userB -> " + r.name() + ": expected 200 but got " + res.getResponse().getStatus());
                }
            }
        }
        assertThat(problems).isEmpty();
    }

    // ---------------------------------------------------------------- 5b. applications

    @Test
    void anotherAccountsApplicationIdUnderMyOwnAccountIdIs404() throws Exception {
        String before = accountSnapshot(userB);
        List<String> problems = new ArrayList<>();
        Set<String> secrets = new java.util.HashSet<>(p2.markers());
        secrets.add(userB.email());
        int checked = 0;
        for (Route r : accountRoutes()) {
            if (!r.path().contains("{app}")) {
                continue;
            }
            // A's own account id, B's application id.
            expect(problems, "userA", r, r.path().replace("{a}", userA.accountId()).replace("{app}", p2.applicationId()), userA.token(), 404, "APPLICATION_NOT_FOUND", secrets);
            // A random id answers the same way.
            expect(problems, "userA (random id)", r, r.path().replace("{a}", userA.accountId()).replace("{app}", UUID.randomUUID().toString()), userA.token(), 404,
                    "APPLICATION_NOT_FOUND", secrets);
            checked++;
        }
        assertThat(checked).isEqualTo(4);
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
        // Control: the same route with A's own application id works.
        assertThat(send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + "/applications/" + p1.applicationId(), null).getResponse().getStatus()).isEqualTo(200);
        // A's list holds only A's application.
        String list = send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + "/applications", null).getResponse().getContentAsString();
        assertThat(list).contains(p1.applicationId()).doesNotContain(p2.applicationId());
        for (String secret : secrets) {
            assertThat(list).doesNotContain(secret);
        }
    }

    @Test
    void myProviderIdWithAForeignCourseFilterIs404AndTheListHoldsOnlyMyApplications() throws Exception {
        String before2 = providerSnapshot(p2);
        MvcResult filtered = send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/applications?courseId=" + p2.courseId(), null);
        assertThat(filtered.getResponse().getStatus()).isEqualTo(404);
        for (String secret : p2.markers()) {
            assertThat(filtered.getResponse().getContentAsString()).doesNotContain(secret);
        }
        String list = send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/applications", null).getResponse().getContentAsString();
        assertThat(list).contains(p1.applicationId()).doesNotContain(p2.applicationId());
        for (String secret : p2.markers()) {
            assertThat(list).doesNotContain(secret);
        }
        // The detail of my own application works and shows the full form (health data decrypted), but not the account behind it.
        String detail = send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/applications/" + p1.applicationId(), null).getResponse().getContentAsString();
        assertThat(detail).contains("AySupportSecretText").contains("Aylastsecret").doesNotContain(userA.email()).doesNotContain(userA.accountId());
        assertThat(providerSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void anAccountOrProviderIdInAnApplicationBodyIsAnUnknownField() throws Exception {
        String before = accountSnapshot(userB);
        String body = applicationJson(p1.courseId(), "Massfirst", "Masslast", "Massguardian", "x", "y");
        for (String field : List.of("accountId", "providerId", "status")) {
            MvcResult r = send(userA.token(), "POST", "/api/v1/accounts/" + userA.accountId() + "/applications",
                    body.replaceFirst("\\{", "{\"" + field + "\":\"" + userB.accountId() + "\","));
            assertThat(r.getResponse().getStatus()).as(field).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("select count(*) from application where applicant_first_name = 'Massfirst'", Integer.class)).isZero();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
    }

    @Test
    void staffAndOwnersHandleApplicationsButAdminsAndOutsidersDoNot() throws Exception {
        // A fresh application, so the shared fixture application stays untouched.
        MvcResult made = send(userA.token(), "POST", "/api/v1/accounts/" + userA.accountId() + "/applications",
                applicationJson(p1.courseId(), "Staffchild", "Staffchildlast", "Staffguardian", "x", "y"));
        assertThat(made.getResponse().getStatus()).as(made.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(made.getResponse().getContentAsString(), "$.id");
        String url = "/api/v1/providers/" + p1.id() + "/applications/" + id;
        // STAFF is a full manager of applications (doc 09 Q4b): review, accept.
        assertThat(send(staff1.token(), "POST", url + "/review", "{\"version\":0}").getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "POST", url + "/accept", "{\"version\":1}").getResponse().getStatus()).isEqualTo(200);
        // An admin and a plain user are refused on every application route of the provider.
        List<String> problems = new ArrayList<>();
        for (Route r : providerRoutes()) {
            if (!r.path().contains("/applications")) {
                continue;
            }
            String path = fill(r.path(), p1.id(), p1, p1.owner().accountId());
            expect(problems, "admin", r, path, admin.token(), 403, "FORBIDDEN", p1.markers());
            expect(problems, "userB", r, path, userB.token(), 403, "FORBIDDEN", p1.markers());
        }
        assertThat(problems).isEmpty();
    }

    // ---------------------------------------------------------------- 5c. course space, inbox, preferences (API step 7)

    /** What the course space of one provider holds: ids to try on the other side, and strings that must never show up there. */
    private record SpaceIds(String announcementId, String eventId, String notificationId, Set<String> markers) {
    }

    private SpaceIds space1;
    private SpaceIds space2;

    /** Lets the user's (new) child be accepted into the provider's course and posts one announcement and one event there. */
    private SpaceIds buildSpace(Prov p, Login applicant, Login approver, String tag) throws Exception {
        String first = tag + "spacefirst";
        String last = tag + "spacelast";
        String made = created(applicant, "/api/v1/accounts/" + applicant.accountId() + "/applications",
                applicationJson(p.courseId(), first, last, tag + "spaceguardian", "x", "y"));
        MvcResult accepted = postAs(approver, "/api/v1/providers/" + p.id() + "/applications/" + read(made, "$.id") + "/accept", "{\"version\":0}");
        assertThat(accepted.getResponse().getStatus()).as(accepted.getResponse().getContentAsString()).isEqualTo(200);
        String annTitle = tag + "SpaceAnnTitle";
        String annBody = tag + "SpaceAnnBody";
        String evtTitle = tag + "SpaceEvtTitle";
        String place = tag + "SpacePlace";
        String base = "/api/v1/providers/" + p.id() + "/courses/" + p.courseId();
        String ann = read(created(p.owner(), base + "/announcements", "{\"title\":\"" + annTitle + "\",\"body\":\"" + annBody + "\",\"pinned\":true}"), "$.id");
        String evt = read(created(p.owner(), base + "/events", "{\"title\":\"" + evtTitle + "\",\"startsAt\":\"2099-01-01T10:00:00Z\",\"place\":\"" + place + "\"}"), "$.id");
        String notif = jdbc.queryForObject("select id::text from notification where account_id = ?::uuid and type = 'NEW_ANNOUNCEMENT' limit 1",
                String.class, applicant.accountId());
        return new SpaceIds(ann, evt, notif, Set.of(first, last, annTitle, annBody, evtTitle, place));
    }

    private void ensureSpaces() throws Exception {
        if (space1 == null) {
            space1 = buildSpace(p1, userA, staff1, "Ay");
            space2 = buildSpace(p2, userB, p2.owner(), "Bee");
        }
    }

    private static final String ANN_BODY = "{\"title\":\"Hijacked\",\"body\":\"Hijacked\"}";
    private static final String EVT_BODY = "{\"title\":\"Hijacked\",\"startsAt\":\"2099-02-01T10:00:00Z\"}";

    private List<Route> spaceAccountRoutes() {
        String a = "/api/v1/accounts/{a}";
        return List.of(
                new Route("GET member announcements", "GET", a + "/courses/{course}/announcements", null),
                new Route("GET member announcement", "GET", a + "/courses/{course}/announcements/{ann}", null, true),
                new Route("GET member events", "GET", a + "/courses/{course}/events", null),
                new Route("GET member event", "GET", a + "/courses/{course}/events/{evt}", null, true),
                new Route("POST member announcement read", "POST", a + "/courses/{course}/announcements/{ann}/read", null, true),
                new Route("POST member event read", "POST", a + "/courses/{course}/events/{evt}/read", null, true),
                new Route("GET upcoming events", "GET", a + "/events", null),
                new Route("GET notifications", "GET", a + "/notifications", null),
                new Route("GET unread-count", "GET", a + "/notifications/unread-count", null),
                new Route("POST notification read", "POST", a + "/notifications/{notif}/read", null, true),
                new Route("POST notifications read-all", "POST", a + "/notifications/read-all", null),
                new Route("GET notification-preferences", "GET", a + "/notification-preferences", null),
                new Route("PUT notification-preferences", "PUT", a + "/notification-preferences",
                        "{\"preferences\":[{\"type\":\"NEW_EVENT\",\"channel\":\"PUSH\",\"enabled\":false}]}"));
    }

    private List<Route> spaceProviderRoutes() {
        String c = "/api/v1/providers/{p}/courses/{course}";
        return List.of(
                new Route("GET announcements", "GET", c + "/announcements", null),
                new Route("POST announcement", "POST", c + "/announcements", ANN_BODY),
                new Route("GET announcement", "GET", c + "/announcements/{ann}", null, true),
                new Route("PUT announcement", "PUT", c + "/announcements/{ann}", ANN_BODY, true),
                new Route("DELETE announcement", "DELETE", c + "/announcements/{ann}", null, true),
                new Route("GET events", "GET", c + "/events", null),
                new Route("POST event", "POST", c + "/events", EVT_BODY),
                new Route("GET event", "GET", c + "/events/{evt}", null, true),
                new Route("PUT event", "PUT", c + "/events/{evt}", EVT_BODY, true),
                new Route("DELETE event", "DELETE", c + "/events/{evt}", null, true),
                new Route("GET members", "GET", c + "/members", null));
    }

    private static String spaceFill(String path, String accountId, String providerId, String courseId, SpaceIds ids) {
        return path.replace("{a}", accountId).replace("{p}", providerId).replace("{course}", courseId)
                .replace("{ann}", ids.announcementId()).replace("{evt}", ids.eventId()).replace("{notif}", ids.notificationId());
    }

    private static String notFoundCodeOf(Route r) {
        return r.path().contains("{ann}") ? "ANNOUNCEMENT_NOT_FOUND" : r.path().contains("{evt}") ? "EVENT_NOT_FOUND"
                : r.path().contains("{notif}") ? "NOTIFICATION_NOT_FOUND" : "COURSE_NOT_FOUND";
    }

    /** Everything the course space and the inbox of the side hold, as text, to compare before and after. */
    private String spaceSnapshot(Prov p, Login account) {
        return agg("select string_agg(to_jsonb(x)::text, '|' order by x.id) from announcement x join course c on c.id = x.course_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(x)::text, '|' order by x.id) from course_event x join course c on c.id = x.course_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(n)::text, '|' order by n.id) from notification n where n.account_id = ?::uuid", account.accountId())
                + agg("select string_agg(to_jsonb(n)::text, '|' order by n.notification_type, n.channel) from notification_preference n where n.account_id = ?::uuid", account.accountId());
    }

    /** The read marks ("x people read this") of all announcements and events of the provider, as text, to compare before and after. */
    private String readMarks(Prov p) {
        return agg("select string_agg(to_jsonb(r)::text, '|' order by r.announcement_id, r.account_id) from announcement_read r "
                + "join announcement x on x.id = r.announcement_id join course c on c.id = x.course_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(r)::text, '|' order by r.event_id, r.account_id) from event_read r "
                + "join course_event x on x.id = r.event_id join course c on c.id = x.course_id where c.provider_id = ?::uuid", p.id());
    }

    @Test
    void courseSpaceAccountRoutesOnAnotherAccountIdAreRefused() throws Exception {
        ensureSpaces();
        String before = spaceSnapshot(p2, userB);
        String readsBefore = readMarks(p2);
        Set<String> secrets = new java.util.HashSet<>(space2.markers());
        secrets.addAll(p2.markers());
        secrets.add(userB.email());
        List<String> problems = new ArrayList<>();
        for (Route r : spaceAccountRoutes()) {
            String url = spaceFill(r.path(), userB.accountId(), p2.id(), p2.courseId(), space2);
            expect(problems, "userA", r, url, userA.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "admin", r, url, admin.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "owner2 on a user's account", r, url, p2.owner().token(), 403, "FORBIDDEN", secrets);
        }
        assertThat(problems).isEmpty();
        assertThat(spaceSnapshot(p2, userB)).isEqualTo(before);
        assertThat(readMarks(p2)).as("nothing was marked read for B by someone else").isEqualTo(readsBefore);
        // Control: the owner of the account gets through on every one of these routes.
        for (Route r : spaceAccountRoutes()) {
            if (r.method().equals("GET")) {
                assertThat(send(userB.token(), "GET", spaceFill(r.path(), userB.accountId(), p2.id(), p2.courseId(), space2), null).getResponse().getStatus())
                        .as(r.name()).isEqualTo(200);
            }
        }
    }

    @Test
    void courseSpaceMyAccountIdWithForeignCourseAndChildIdsIs404AndNothingChanges() throws Exception {
        ensureSpaces();
        String beforeB = spaceSnapshot(p2, userB);
        String beforeA = spaceSnapshot(p1, userA);
        String readsB = readMarks(p2);
        Set<String> secrets = new java.util.HashSet<>(space2.markers());
        secrets.addAll(p2.markers());
        secrets.add(userB.email());
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : spaceAccountRoutes()) {
            if (r.path().contains("{course}")) {
                // A is accepted in P1's course, not in P2's: P2's course answers like a course that does not exist, whatever the child id.
                expect(problems, "userA, P2 course", r, spaceFill(r.path(), userA.accountId(), p2.id(), p2.courseId(), space2), userA.token(), 404, "COURSE_NOT_FOUND", secrets);
                expect(problems, "userA, random course", r, spaceFill(r.path(), userA.accountId(), p2.id(), UUID.randomUUID().toString(), space1), userA.token(), 404,
                        "COURSE_NOT_FOUND", secrets);
                if (r.path().contains("{ann}") || r.path().contains("{evt}")) {
                    // A's own course with P2's announcement or event id.
                    expect(problems, "userA, own course, P2's id", r, spaceFill(r.path(), userA.accountId(), p1.id(), p1.courseId(), space2), userA.token(), 404,
                            notFoundCodeOf(r), secrets);
                    // Control: the same route with the right ids.
                    assertThat(send(userA.token(), r.method(), spaceFill(r.path(), userA.accountId(), p1.id(), p1.courseId(), space1), null).getResponse().getStatus())
                            .as(r.name()).isIn(200, 204);
                    checked++;
                }
            } else if (r.path().contains("{notif}")) {
                expect(problems, "userA, B's notification", r, spaceFill(r.path(), userA.accountId(), p2.id(), p2.courseId(), space2), userA.token(), 404,
                        "NOTIFICATION_NOT_FOUND", secrets);
                expect(problems, "userA, random notification", r, spaceFill(r.path(), userA.accountId(), p2.id(), p2.courseId(),
                        new SpaceIds(space2.announcementId(), space2.eventId(), UUID.randomUUID().toString(), Set.of())), userA.token(), 404, "NOTIFICATION_NOT_FOUND", secrets);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(5);
        assertThat(problems).isEmpty();
        assertThat(spaceSnapshot(p2, userB)).isEqualTo(beforeB);
        assertThat(readMarks(p2)).as("nothing was marked read in P2's space").isEqualTo(readsB);
        assertThat(spaceSnapshot(p1, userA)).isEqualTo(beforeA);
        // A's lists hold only A's content.
        for (String list : List.of("/courses/" + p1.courseId() + "/announcements", "/courses/" + p1.courseId() + "/events", "/events", "/notifications")) {
            String body = send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + list, null).getResponse().getContentAsString();
            for (String secret : secrets) {
                assertThat(body).as(list).doesNotContain(secret);
            }
        }
    }

    @Test
    void courseSpaceProviderRoutesOnAForeignProviderIdAreRefused() throws Exception {
        ensureSpaces();
        String before = spaceSnapshot(p2, userB);
        Set<String> secrets = new java.util.HashSet<>(space2.markers());
        secrets.addAll(p2.markers());
        List<String> problems = new ArrayList<>();
        for (Route r : spaceProviderRoutes()) {
            String url = spaceFill(r.path(), userA.accountId(), p2.id(), p2.courseId(), space2);
            expect(problems, "owner1 on P2", r, url, p1.owner().token(), 403, "FORBIDDEN", secrets);
            expect(problems, "staff of P1 on P2", r, url, staff1.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "userA on P2", r, url, userA.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "admin on P2", r, url, admin.token(), 403, "FORBIDDEN", secrets);
            // A random provider id answers the same way.
            expect(problems, "owner1 on a random provider", r, spaceFill(r.path(), userA.accountId(), UUID.randomUUID().toString(), p2.courseId(), space2),
                    p1.owner().token(), 403, "FORBIDDEN", secrets);
            // The member of the course is no staff of it either.
            expect(problems, "student of P2's course", r, url, userB.token(), 403, "FORBIDDEN", secrets);
            // And the other way round.
            String back = spaceFill(r.path(), userA.accountId(), p1.id(), p1.courseId(), space1);
            expect(problems, "owner2 on P1", r, back, p2.owner().token(), 403, "FORBIDDEN", space1.markers());
        }
        assertThat(problems).isEmpty();
        assertThat(spaceSnapshot(p2, userB)).isEqualTo(before);
    }

    @Test
    void courseSpaceMyProviderIdWithForeignCourseAndChildIdsIs404AndTheOtherSideIsUntouched() throws Exception {
        ensureSpaces();
        String before = spaceSnapshot(p2, userB);
        Set<String> secrets = new java.util.HashSet<>(space2.markers());
        secrets.addAll(p2.markers());
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : spaceProviderRoutes()) {
            // P1's id with P2's course id: the course is not P1's.
            expect(problems, "owner1, P2 course", r, spaceFill(r.path(), "x", p1.id(), p2.courseId(), space2), p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets);
            expect(problems, "staff1, P2 course", r, spaceFill(r.path(), "x", p1.id(), p2.courseId(), space2), staff1.token(), 404, "COURSE_NOT_FOUND", secrets);
            expect(problems, "owner1, random course", r, spaceFill(r.path(), "x", p1.id(), UUID.randomUUID().toString(), space1), p1.owner().token(), 404,
                    "COURSE_NOT_FOUND", secrets);
            if (r.path().contains("{ann}") || r.path().contains("{evt}")) {
                // P1's own course with P2's announcement or event id.
                expect(problems, "owner1, own course, P2's id", r, spaceFill(r.path(), "x", p1.id(), p1.courseId(), space2), p1.owner().token(), 404, notFoundCodeOf(r), secrets);
                expect(problems, "staff1, own course, P2's id", r, spaceFill(r.path(), "x", p1.id(), p1.courseId(), space2), staff1.token(), 404, notFoundCodeOf(r), secrets);
                checked++;
            }
        }
        assertThat(checked).isEqualTo(6);
        assertThat(problems).isEmpty();
        assertThat(spaceSnapshot(p2, userB)).isEqualTo(before);
        // Control and no mixing: owner and STAFF read their own space, which holds none of P2's content.
        for (Login who : List.of(p1.owner(), staff1)) {
            for (String list : List.of("/announcements", "/events", "/members")) {
                MvcResult res = send(who.token(), "GET", "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + list, null);
                assertThat(res.getResponse().getStatus()).isEqualTo(200);
                for (String secret : secrets) {
                    assertThat(res.getResponse().getContentAsString()).as(list).doesNotContain(secret);
                }
            }
        }
        // The member list shows the student's name but never the account behind it.
        String members = send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/members", null).getResponse().getContentAsString();
        assertThat(members).contains("Ayspacefirst").doesNotContain(userA.email()).doesNotContain(userA.accountId());
    }

    @Test
    void staffMayPostInTheSpaceButAnIdInTheBodyIsAnUnknownField() throws Exception {
        ensureSpaces();
        String base = "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId();
        assertThat(send(staff1.token(), "POST", base + "/announcements", "{\"title\":\"By staff\",\"body\":\"ok\"}").getResponse().getStatus()).isEqualTo(201);
        for (String field : List.of("courseId", "providerId", "authorAccountId", "accountId")) {
            MvcResult r = send(staff1.token(), "POST", base + "/announcements", "{\"" + field + "\":\"" + p2.courseId() + "\",\"title\":\"x\",\"body\":\"y\"}");
            assertThat(r.getResponse().getStatus()).as(field).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- 5d. chat and reports (API step 8)

    /** One chat thread of one side with its messages. {@code markers} must never show up on the other side. */
    private record ChatIds(String conversationId, String firstMessageId, String replyMessageId, Set<String> markers) {
    }

    private ChatIds chat1;
    private ChatIds chat2;

    /** The user starts a thread with the provider, says something, and the owner replies. */
    private ChatIds buildChat(Prov p, Login user, String tag) throws Exception {
        String said = tag + "ChatUserSecretText";
        String replied = tag + "ChatReplySecretText";
        // 201 for a new thread, 200 when the user already applied to this provider (applying creates the thread).
        MvcResult startedResult = postAs(user, "/api/v1/accounts/" + user.accountId() + "/conversations",
                "{\"providerId\":\"" + p.id() + "\",\"courseId\":\"" + p.courseId() + "\",\"body\":\"" + said + "\"}");
        assertThat(startedResult.getResponse().getStatus()).as(startedResult.getResponse().getContentAsString()).isIn(200, 201);
        String started = startedResult.getResponse().getContentAsString();
        String id = read(started, "$.id");
        String reply = created(p.owner(), "/api/v1/providers/" + p.id() + "/conversations/" + id + "/messages", "{\"body\":\"" + replied + "\"}");
        String first = read(send(user.token(), "GET", "/api/v1/accounts/" + user.accountId() + "/conversations/" + id + "/messages", null)
                .getResponse().getContentAsString(), "$.items[?(@.body=='" + said + "')].id").replaceAll("[\\[\\]\"]", "");
        return new ChatIds(id, first, read(reply, "$.id"), Set.of(said, replied, id, first, read(reply, "$.id")));
    }

    private void ensureChats() throws Exception {
        if (chat1 == null) {
            chat1 = buildChat(p1, userA, "Ay");
            chat2 = buildChat(p2, userB, "Bee");
        }
    }

    private static final String CHAT_MSG = "{\"body\":\"Hijacked chat text\"}";

    private List<Route> chatAccountRoutes() {
        String c = "/api/v1/accounts/{a}/conversations";
        return List.of(
                new Route("POST conversation (start)", "POST", c, "{\"providerId\":\"{p}\",\"body\":\"Hijacked chat text\"}"),
                new Route("GET conversations", "GET", c, null),
                new Route("GET conversation", "GET", c + "/{conv}", null, true),
                new Route("GET conversation messages", "GET", c + "/{conv}/messages", null, true),
                new Route("GET conversation messages after", "GET", c + "/{conv}/messages?after={msg}", null, true),
                new Route("POST conversation message", "POST", c + "/{conv}/messages", CHAT_MSG, true),
                new Route("POST conversation read", "POST", c + "/{conv}/read", null, true),
                new Route("POST conversation block", "POST", c + "/{conv}/block", null, true),
                new Route("POST conversation unblock", "POST", c + "/{conv}/unblock", null, true),
                new Route("POST report", "POST", "/api/v1/accounts/{a}/reports", "{\"targetType\":\"MESSAGE\",\"targetId\":\"{msg}\",\"reason\":\"Hijacked report\"}"),
                new Route("GET reports", "GET", "/api/v1/accounts/{a}/reports", null));
    }

    private List<Route> chatProviderRoutes() {
        String c = "/api/v1/providers/{p}/conversations";
        return List.of(
                new Route("GET provider conversations", "GET", c, null),
                new Route("GET provider conversation", "GET", c + "/{conv}", null, true),
                new Route("GET provider conversation messages", "GET", c + "/{conv}/messages", null, true),
                new Route("GET provider conversation messages after", "GET", c + "/{conv}/messages?after={msg}", null, true),
                new Route("POST provider conversation message", "POST", c + "/{conv}/messages", CHAT_MSG, true),
                new Route("POST provider conversation read", "POST", c + "/{conv}/read", null, true),
                new Route("POST provider conversation block", "POST", c + "/{conv}/block", null, true),
                new Route("POST provider conversation unblock", "POST", c + "/{conv}/unblock", null, true),
                new Route("POST application conversation (start)", "POST", "/api/v1/providers/{p}/applications/{app}/conversation", CHAT_MSG, true));
    }

    private static String chatFill(String path, String accountId, String providerId, String applicationId, ChatIds ids) {
        return path.replace("{a}", accountId).replace("{p}", providerId).replace("{conv}", ids.conversationId())
                .replace("{msg}", ids.firstMessageId()).replace("{app}", String.valueOf(applicationId));
    }

    /** Every chat and report row that belongs to one user account or provider, as text, to compare before and after. */
    private String chatSnapshot(Login user, Prov p) {
        return agg("select string_agg(to_jsonb(c)::text, '|' order by c.id) from conversation c where c.user_account_id = ?::uuid", user.accountId())
                + agg("select string_agg(to_jsonb(m)::text, '|' order by m.id) from message m join conversation c on c.id = m.conversation_id where c.user_account_id = ?::uuid", user.accountId())
                + agg("select string_agg(to_jsonb(m)::text, '|' order by m.id) from message m join conversation c on c.id = m.conversation_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(r)::text, '|' order by r.conversation_id, r.account_id) from conversation_read_state r join conversation c on c.id = r.conversation_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(r)::text, '|' order by r.id) from report r where r.reporter_account_id = ?::uuid", user.accountId())
                + agg("select string_agg(to_jsonb(n)::text, '|' order by n.id) from notification n where n.account_id = ?::uuid", user.accountId());
    }

    private Set<String> chatSecrets(ChatIds ids, Prov p, Login user) {
        Set<String> secrets = new java.util.HashSet<>(ids.markers());
        secrets.addAll(p.markers());
        secrets.add(user.email());
        secrets.add(user.accountId());
        return secrets;
    }

    @Test
    void chatAccountRoutesOnAnotherAccountIdAreRefused() throws Exception {
        ensureChats();
        String before = chatSnapshot(userB, p2);
        Set<String> secrets = chatSecrets(chat2, p2, userB);
        secrets.add(B_LAST_NAME);
        List<String> problems = new ArrayList<>();
        for (Route r : chatAccountRoutes()) {
            String url = chatFill(r.path(), userB.accountId(), p2.id(), p2.applicationId(), chat2);
            Route withBody = new Route(r.name(), r.method(), r.path(), r.body() == null ? null : r.body().replace("{p}", p2.id()).replace("{msg}", chat2.firstMessageId()), r.child());
            expect(problems, "userA", withBody, url, userA.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "admin", withBody, url, admin.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "owner2 on a user's account", withBody, url, p2.owner().token(), 403, "FORBIDDEN", secrets);
            expect(problems, "owner1 on a user's account", withBody, url, p1.owner().token(), 403, "FORBIDDEN", secrets);
        }
        assertThat(problems).isEmpty();
        assertThat(chatSnapshot(userB, p2)).isEqualTo(before);
        // Control: B gets through on every read route.
        for (Route r : chatAccountRoutes()) {
            if (r.method().equals("GET")) {
                assertThat(send(userB.token(), "GET", chatFill(r.path(), userB.accountId(), p2.id(), p2.applicationId(), chat2), null).getResponse().getStatus())
                        .as(r.name()).isEqualTo(200);
            }
        }
    }

    @Test
    void chatMyAccountIdWithAForeignConversationOrMessageIdIs404AndNothingChanges() throws Exception {
        ensureChats();
        String beforeB = chatSnapshot(userB, p2);
        String beforeA = chatSnapshot(userA, p1);
        Set<String> secrets = chatSecrets(chat2, p2, userB);
        secrets.add(B_LAST_NAME);
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : chatAccountRoutes()) {
            if (!r.path().contains("{conv}")) {
                continue;
            }
            // A's own account id with B's conversation id (and with a random one): the same 404 CONVERSATION_NOT_FOUND.
            String foreign = chatFill(r.path(), userA.accountId(), p2.id(), p2.applicationId(), chat2);
            Route body = new Route(r.name(), r.method(), r.path(), r.body(), r.child());
            expect(problems, "userA, B's conversation", body, foreign, userA.token(), 404, "CONVERSATION_NOT_FOUND", secrets);
            String random = foreign.replace(chat2.conversationId(), UUID.randomUUID().toString());
            expect(problems, "userA, random conversation", body, random, userA.token(), 404, "CONVERSATION_NOT_FOUND", secrets);
            checked++;
        }
        assertThat(checked).isEqualTo(7);
        // A message id of B's thread as a cursor in A's own thread, and as the target of a report: 404, nothing stored.
        String ownMessages = "/api/v1/accounts/" + userA.accountId() + "/conversations/" + chat1.conversationId() + "/messages";
        for (String cursor : List.of("after", "before")) {
            MvcResult res = send(userA.token(), "GET", ownMessages + "?" + cursor + "=" + chat2.firstMessageId(), null);
            assertThat(res.getResponse().getStatus()).as(cursor).isEqualTo(404);
            assertThat(res.getResponse().getContentAsString()).contains("MESSAGE_NOT_FOUND");
            for (String secret : secrets) {
                assertThat(res.getResponse().getContentAsString()).doesNotContain(secret);
            }
        }
        for (String target : List.of(chat2.firstMessageId(), chat2.replyMessageId(), UUID.randomUUID().toString())) {
            MvcResult res = send(userA.token(), "POST", "/api/v1/accounts/" + userA.accountId() + "/reports",
                    "{\"targetType\":\"MESSAGE\",\"targetId\":\"" + target + "\",\"reason\":\"Hijacked report\"}");
            assertThat(res.getResponse().getStatus()).as("report " + target).isEqualTo(404);
            assertThat(res.getResponse().getContentAsString()).contains("MESSAGE_NOT_FOUND");
        }
        assertThat(problems).isEmpty();
        assertThat(chatSnapshot(userB, p2)).isEqualTo(beforeB);
        assertThat(chatSnapshot(userA, p1)).isEqualTo(beforeA);
        // A's lists hold A's thread only: nothing of B's, whatever the paging.
        for (String list : List.of("/conversations", "/conversations?size=1", "/conversations/" + chat1.conversationId(), "/conversations/" + chat1.conversationId() + "/messages",
                "/reports", "/notifications")) {
            String text = send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + list, null).getResponse().getContentAsString();
            for (String secret : secrets) {
                assertThat(text).as(list).doesNotContain(secret);
            }
        }
        assertThat(send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + "/conversations", null).getResponse().getContentAsString()).contains(chat1.conversationId());
    }

    @Test
    void chatProviderRoutesOnAForeignProviderIdAreRefused() throws Exception {
        ensureChats();
        String before = chatSnapshot(userB, p2);
        Set<String> secrets = chatSecrets(chat2, p2, userB);
        secrets.add(B_LAST_NAME);
        List<String> problems = new ArrayList<>();
        for (Route r : chatProviderRoutes()) {
            String url = chatFill(r.path(), userA.accountId(), p2.id(), p2.applicationId(), chat2);
            expect(problems, "owner1 on P2", r, url, p1.owner().token(), 403, "FORBIDDEN", secrets);
            expect(problems, "staff of P1 on P2", r, url, staff1.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "userA on P2", r, url, userA.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "userB (the other side of the thread) on P2", r, url, userB.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "admin on P2", r, url, admin.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "owner1 on a random provider", r, chatFill(r.path(), userA.accountId(), UUID.randomUUID().toString(), p2.applicationId(), chat2),
                    p1.owner().token(), 403, "FORBIDDEN", secrets);
            // And the other way round.
            expect(problems, "owner2 on P1", r, chatFill(r.path(), userA.accountId(), p1.id(), p1.applicationId(), chat1), p2.owner().token(), 403, "FORBIDDEN", chatSecrets(chat1, p1, userA));
        }
        assertThat(problems).isEmpty();
        assertThat(chatSnapshot(userB, p2)).isEqualTo(before);
    }

    @Test
    void chatMyProviderIdWithAForeignConversationOrApplicationIdIs404AndTheOtherSideIsUntouched() throws Exception {
        ensureChats();
        String before = chatSnapshot(userB, p2);
        String beforeA = chatSnapshot(userA, p1);
        Set<String> secrets = chatSecrets(chat2, p2, userB);
        secrets.add(B_LAST_NAME);
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : chatProviderRoutes()) {
            if (!r.child()) {
                continue;
            }
            boolean start = r.path().contains("{app}");
            // P1's id with P2's conversation (or application) id: not P1's, so 404; the same for a random id.
            String foreign = chatFill(r.path(), userA.accountId(), p1.id(), p2.applicationId(), chat2);
            String code = start ? "APPLICATION_NOT_FOUND" : "CONVERSATION_NOT_FOUND";
            expect(problems, "owner1, P2's id", r, foreign, p1.owner().token(), 404, code, secrets);
            expect(problems, "staff1, P2's id", r, foreign, staff1.token(), 404, code, secrets);
            expect(problems, "owner1, random id", r, foreign.replace(start ? p2.applicationId() : chat2.conversationId(), UUID.randomUUID().toString()),
                    p1.owner().token(), 404, code, secrets);
            checked++;
        }
        assertThat(checked).isEqualTo(8);
        assertThat(problems).isEmpty();
        assertThat(chatSnapshot(userB, p2)).isEqualTo(before);
        assertThat(chatSnapshot(userA, p1)).isEqualTo(beforeA);
        // Owner and STAFF of P1 list and read only P1's threads, which hold none of P2's content.
        for (Login who : List.of(p1.owner(), staff1)) {
            for (String path : List.of("/conversations", "/conversations/" + chat1.conversationId(), "/conversations/" + chat1.conversationId() + "/messages")) {
                MvcResult res = send(who.token(), "GET", "/api/v1/providers/" + p1.id() + path, null);
                assertThat(res.getResponse().getStatus()).as(path).isEqualTo(200);
                for (String secret : secrets) {
                    assertThat(res.getResponse().getContentAsString()).as(path).doesNotContain(secret);
                }
            }
        }
        // The provider sees the user's name, never the account behind it.
        String list = send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/conversations", null).getResponse().getContentAsString();
        assertThat(list).contains(chat1.conversationId()).doesNotContain(userA.email()).doesNotContain(userA.accountId());
    }

    @Test
    void chatBodiesNameNoSideOrOwner() throws Exception {
        ensureChats();
        for (String field : List.of("accountId", "userAccountId", "senderAccountId", "conversationId", "providerId")) {
            MvcResult res = send(staff1.token(), "POST", "/api/v1/providers/" + p1.id() + "/conversations/" + chat1.conversationId() + "/messages",
                    "{\"body\":\"x\",\"" + field + "\":\"" + p2.id() + "\"}");
            assertThat(res.getResponse().getStatus()).as(field).isEqualTo(400);
            res = send(userA.token(), "POST", "/api/v1/accounts/" + userA.accountId() + "/conversations/" + chat1.conversationId() + "/messages",
                    "{\"body\":\"x\",\"" + field + "\":\"" + p2.id() + "\"}");
            assertThat(res.getResponse().getStatus()).as(field).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- 5e. account settings (sessions, email change, blocks, data export)

    private List<Route> settingsRoutes() {
        String a = "/api/v1/accounts/{a}";
        return List.of(
                new Route("GET sessions", "GET", a + "/sessions", null),
                new Route("DELETE session", "DELETE", a + "/sessions/{sess}", null, true),
                new Route("POST email-change/code", "POST", a + "/email-change/code", null),
                new Route("POST email-change", "POST", a + "/email-change", "{\"newEmail\":\"intruder@example.test\",\"currentPassword\":\"" + PASSWORD + "\"}"),
                new Route("POST email-change/confirm", "POST", a + "/email-change/confirm", "{\"code\":\"123456\"}"),
                new Route("GET blocks", "GET", a + "/blocks", null),
                new Route("GET data-export", "GET", a + "/data-export", null));
    }

    private String sessionIdOf(Login who) throws Exception {
        return read(send(who.token(), "GET", "/api/v1/accounts/" + who.accountId() + "/sessions", null).getResponse().getContentAsString(), "$[0].id");
    }

    private static String settingsFill(String path, String accountId, String sessionId) {
        return path.replace("{a}", accountId).replace("{sess}", sessionId);
    }

    @Test
    void settingsRoutesOnAnotherAccountIdAreRefusedForUsersAndAdmins() throws Exception {
        String bSession = sessionIdOf(userB);
        String before = accountSnapshot(userB);
        List<String> problems = new ArrayList<>();
        Set<String> secrets = Set.of(userB.email(), bSession);
        for (Route r : settingsRoutes()) {
            String url = settingsFill(r.path(), userB.accountId(), bSession);
            expect(problems, "userA", r, url, userA.token(), 403, "FORBIDDEN", secrets);
            // These routes are self only: an admin is refused as well, also on the read routes.
            expect(problems, "admin", r, url, admin.token(), 403, "FORBIDDEN", secrets);
        }
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
        assertThat(sessionIdOf(userB)).isEqualTo(bSession);
        // B's own token still works: the session was not ended.
        assertThat(send(userB.token(), "GET", "/api/v1/accounts/" + userB.accountId(), null).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void myAccountIdWithAForeignOrRandomSessionIdIs404AndTheOtherSessionSurvives() throws Exception {
        String bSession = sessionIdOf(userB);
        String before = accountSnapshot(userB);
        Route r = new Route("DELETE session", "DELETE", "/api/v1/accounts/{a}/sessions/{sess}", null, true);
        List<String> problems = new ArrayList<>();
        expect(problems, "userA", r, settingsFill(r.path(), userA.accountId(), bSession), userA.token(), 404, "SESSION_NOT_FOUND", Set.of(userB.email()));
        expect(problems, "userA (random id)", r, settingsFill(r.path(), userA.accountId(), UUID.randomUUID().toString()), userA.token(), 404, "SESSION_NOT_FOUND", Set.of());
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(before);
        assertThat(sessionIdOf(userB)).isEqualTo(bSession);
        // A's list never shows B's session.
        assertThat(send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + "/sessions", null).getResponse().getContentAsString()).doesNotContain(bSession);
    }

    @Test
    void settingsReadRoutesWorkForTheOwner() throws Exception {
        // Positive control: the same GET routes with the right id are not refused, so the refusals above are not vacuous.
        for (Route r : settingsRoutes()) {
            if (r.method().equals("GET")) {
                MvcResult res = send(userB.token(), "GET", settingsFill(r.path(), userB.accountId(), "x"), null);
                assertThat(res.getResponse().getStatus()).as(r.name()).isEqualTo(200);
            }
        }
    }

    // ---------------------------------------------------------------- 5f. saved courses (Kaydettiklerim)

    private List<Route> savedRoutes() {
        String a = "/api/v1/accounts/{a}/saved-courses";
        return List.of(
                new Route("GET saved-courses", "GET", a, null),
                new Route("GET saved-courses/ids", "GET", a + "/ids", null),
                new Route("PUT saved-course", "PUT", a + "/{c}", null),
                new Route("DELETE saved-course", "DELETE", a + "/{c}", null));
    }

    private static String savedFill(String path, String accountId, String courseId) {
        return path.replace("{a}", accountId).replace("{c}", courseId);
    }

    private String savedSnapshot(Login who) {
        return jdbc.queryForList("select course_id::text || '@' || saved_at::text from saved_course where account_id = ?::uuid order by course_id", String.class,
                who.accountId()).toString();
    }

    @Test
    void savedCourseRoutesOnAnotherAccountIdAreRefusedAndNothingChanges() throws Exception {
        // B saved P2's course (a row of B, inserted directly so the matrix does not depend on the save route).
        jdbc.update("insert into saved_course (account_id, course_id) values (?::uuid, ?::uuid) on conflict do nothing", userB.accountId(), p2.courseId());
        String before = savedSnapshot(userB);
        String aBefore = savedSnapshot(userA);
        List<String> problems = new ArrayList<>();
        Set<String> secrets = Set.of(userB.email(), p2.courseId());
        for (Route r : savedRoutes()) {
            String url = savedFill(r.path(), userB.accountId(), p2.courseId());
            expect(problems, "userA", r, url, userA.token(), 403, "FORBIDDEN", secrets);
            // Self only: an admin is refused as well, also on the reads.
            expect(problems, "admin", r, url, admin.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "owner of P2", r, url, p2.owner().token(), 403, "FORBIDDEN", secrets);
        }
        assertThat(problems).isEmpty();
        assertThat(savedSnapshot(userB)).isEqualTo(before);
        assertThat(savedSnapshot(userA)).isEqualTo(aBefore);
    }

    @Test
    void myOwnSavedCoursesNeverShowOrChangeSomeoneElsesAndTheReadsWorkForTheOwner() throws Exception {
        jdbc.update("insert into saved_course (account_id, course_id) values (?::uuid, ?::uuid) on conflict do nothing", userB.accountId(), p2.courseId());
        String before = savedSnapshot(userB);
        String a = "/api/v1/accounts/" + userA.accountId() + "/saved-courses";
        // A's list and ids never hold B's course; A removing the same course id removes nothing of B.
        assertThat(send(userA.token(), "GET", a, null).getResponse().getContentAsString()).doesNotContain(p2.courseId());
        assertThat(send(userA.token(), "GET", a + "/ids", null).getResponse().getContentAsString()).doesNotContain(p2.courseId());
        assertThat(send(userA.token(), "DELETE", a + "/" + p2.courseId(), null).getResponse().getStatus()).isEqualTo(204);
        assertThat(savedSnapshot(userB)).isEqualTo(before);
        // An unknown course id under my own account is the usual 404, and saves nothing.
        MvcResult unknown = send(userA.token(), "PUT", a + "/" + UUID.randomUUID(), null);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        // Positive control: B's own reads work and show the course.
        for (Route r : savedRoutes()) {
            if (r.method().equals("GET")) {
                MvcResult res = send(userB.token(), "GET", savedFill(r.path(), userB.accountId(), p2.courseId()), null);
                assertThat(res.getResponse().getStatus()).as(r.name()).isEqualTo(200);
                assertThat(res.getResponse().getContentAsString()).as(r.name()).contains(p2.courseId());
            }
        }
    }

    // ---------------------------------------------------------------- students (M1, doc 30)

    private String studentP1;
    private String enrolmentP1;
    private String studentP2;
    private String enrolmentP2;

    private static final String STUDENT_SECRET = "StudentSecretLastName";

    private String[] ensureStudent(Prov p, String tag) throws Exception {
        String body = "{\"firstName\":\"" + tag + "first\",\"lastName\":\"" + STUDENT_SECRET + tag + "\",\"birthDate\":\""
                + java.time.LocalDate.now().minusYears(10).minusDays(40) + "\",\"gender\":\"FEMALE\",\"guardianFirstName\":\"Gfirst\","
                + "\"guardianLastName\":\"Glast\",\"guardianPhone\":\"0532 123 45 67\",\"courseIds\":[\"" + p.courseId() + "\"]}";
        String json = created(p.owner(), "/api/v1/providers/" + p.id() + "/students", body);
        return new String[] {read(json, "$.id"), read(json, "$.enrolments[0].id")};
    }

    private void ensureStudents() throws Exception {
        if (studentP1 != null) {
            return;
        }
        String[] a = ensureStudent(p1, "One");
        studentP1 = a[0];
        enrolmentP1 = a[1];
        String[] b = ensureStudent(p2, "Two");
        studentP2 = b[0];
        enrolmentP2 = b[1];
    }

    private List<Route> studentRoutes() {
        String s = "/api/v1/providers/{p}/students";
        return List.of(
                new Route("GET students", "GET", s, null),
                new Route("POST student", "POST", s, "{\"firstName\":\"Intruder\",\"lastName\":\"Person\",\"birthDate\":\"1990-01-01\"}"),
                new Route("GET students of a course", "GET", s + "?courseId={course}", null, true),
                new Route("GET students/counts", "GET", s + "/counts", null),
                new Route("GET students/counts of a course", "GET", s + "/counts?courseId={course}", null, true),
                new Route("GET student", "GET", s + "/{student}", null, true),
                new Route("PUT student", "PUT", s + "/{student}",
                        "{\"version\":0,\"firstName\":\"Hijacked\",\"lastName\":\"Person\",\"birthDate\":\"1990-01-01\"}", true),
                new Route("POST student/status", "POST", s + "/{student}/status", "{\"status\":\"PASSIVE\"}", true),
                new Route("DELETE student", "DELETE", s + "/{student}", null, true),
                new Route("POST student/enrolments", "POST", s + "/{student}/enrolments", "{\"courseId\":\"{course}\"}", true),
                new Route("POST enrolment/end", "POST", s + "/{student}/enrolments/{enrolment}/end", null, true),
                new Route("PUT enrolment", "PUT", s + "/{student}/enrolments/{enrolment}",
                        "{\"startDate\":\"2026-01-01\",\"firstDuesPeriodStart\":\"2026-02-01\"}", true));
    }

    private String studentFill(String path, Prov p, String student, String enrolment) {
        return path.replace("{p}", p.id()).replace("{course}", p.courseId()).replace("{student}", student).replace("{enrolment}", enrolment);
    }

    private Route filled(Route r, Prov p, String student, String enrolment) {
        return new Route(r.name(), r.method(), r.path(), r.body() == null ? null
                : r.body().replace("{course}", p.courseId()), r.child());
    }

    private String studentSnapshot(Prov p) {
        return agg("select string_agg(to_jsonb(s)::text, '|' order by s.id) from student s where provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(e)::text, '|' order by e.id) from course_enrolment e join student s on s.id = e.student_id where s.provider_id = ?::uuid", p.id());
    }

    @Test
    void studentRoutesOnAForeignProviderIdAreRefusedForEveryoneButTheOwnTeam() throws Exception {
        ensureStudents();
        String before1 = studentSnapshot(p1);
        String before2 = studentSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst");
        Set<String> secrets1 = Set.of(STUDENT_SECRET + "One", "Onefirst");
        List<String> problems = new ArrayList<>();
        for (Route r0 : studentRoutes()) {
            Route r2 = filled(r0, p2, studentP2, enrolmentP2);
            String u2 = studentFill(r0.path(), p2, studentP2, enrolmentP2);
            expect(problems, "owner1", r2, u2, p1.owner().token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "staff1", r2, u2, staff1.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "userA", r2, u2, userA.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "admin", r2, u2, admin.token(), 403, "FORBIDDEN", secrets2);
            Route r1 = filled(r0, p1, studentP1, enrolmentP1);
            expect(problems, "owner2", r1, studentFill(r0.path(), p1, studentP1, enrolmentP1), p2.owner().token(), 403, "FORBIDDEN", secrets1);
        }
        assertThat(problems).isEmpty();
        assertThat(studentSnapshot(p1)).isEqualTo(before1);
        assertThat(studentSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void myProviderIdWithAForeignStudentOrEnrolmentIdIs404AndTheOtherSideIsUntouched() throws Exception {
        ensureStudents();
        String before2 = studentSnapshot(p2);
        String before1 = studentSnapshot(p1);
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r0 : studentRoutes()) {
            if (!r0.path().contains("{student}")) {
                continue;
            }
            // P1's path with P2's student (and enrolment): 404 for the owner and for STAFF.
            Route r = filled(r0, p1, studentP2, enrolmentP2);
            String url = studentFill(r0.path(), p1, studentP2, enrolmentP2);
            String expectedCode = r0.name().equals("GET students of a course") ? "COURSE_NOT_FOUND" : "STUDENT_NOT_FOUND";
            if (r0.name().equals("GET students of a course")) {
                // a foreign course filter
                url = studentFill(r0.path(), p1, studentP1, enrolmentP1).replace(p1.courseId(), p2.courseId());
            }
            expect(problems, "owner1 (foreign student)", r, url, p1.owner().token(), 404, expectedCode, Set.of(STUDENT_SECRET + "Two", "Twofirst"));
            expect(problems, "staff1 (foreign student)", r, url, staff1.token(), 404, expectedCode, Set.of(STUDENT_SECRET + "Two", "Twofirst"));
            checked++;
            // My own student with the other provider's enrolment id: 404 ENROLMENT_NOT_FOUND.
            if (r0.path().contains("{enrolment}")) {
                Route own = filled(r0, p1, studentP1, enrolmentP2);
                expect(problems, "owner1 (foreign enrolment)", own, studentFill(r0.path(), p1, studentP1, enrolmentP2), p1.owner().token(), 404,
                        "ENROLMENT_NOT_FOUND", Set.of(STUDENT_SECRET + "Two"));
            }
        }
        assertThat(checked).isGreaterThan(5);
        assertThat(problems).isEmpty();
        assertThat(studentSnapshot(p2)).isEqualTo(before2);
        assertThat(studentSnapshot(p1)).isEqualTo(before1);
    }

    @Test
    void staffReadsAndAnonymousIs401OnEveryStudentRoute() throws Exception {
        ensureStudents();
        List<String> problems = new ArrayList<>();
        for (Route r0 : studentRoutes()) {
            expect(problems, "anonymous", filled(r0, p2, studentP2, enrolmentP2), studentFill(r0.path(), p2, studentP2, enrolmentP2), null, 401,
                    "UNAUTHENTICATED", Set.of(STUDENT_SECRET + "Two"));
        }
        assertThat(problems).isEmpty();
        // Not vacuous: STAFF of P1 reads the student list and one student of P1.
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/students", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/students/" + studentP1, null).getResponse().getStatus()).isEqualTo(200);
    }

    // ---------------------------------------------------------------- attendance (M3, doc 32)

    private String sessionP1;
    private String sessionP1OtherCourse;
    private String courseP1Other;
    private String sessionP2;

    private void ensureAttendance() throws Exception {
        if (sessionP1 != null) {
            return;
        }
        ensureStudents(); // each provider has a student enrolled (today) in its course
        String now = java.time.Instant.now().toString();
        String entries = "\"entries\":[{\"studentId\":\"%s\",\"present\":false,\"note\":\"AttendanceSecretNote\"}]";
        sessionP1 = read(created(p1.owner(), "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/attendance",
                "{\"heldAt\":\"" + now + "\"," + entries.formatted(studentP1) + "}"), "$.id");
        sessionP2 = read(created(p2.owner(), "/api/v1/providers/" + p2.id() + "/courses/" + p2.courseId() + "/attendance",
                "{\"heldAt\":\"" + now + "\"," + entries.formatted(studentP2) + "}"), "$.id");
        courseP1Other = read(created(p1.owner(), "/api/v1/providers/" + p1.id() + "/courses", courseBody("COURSE-OTHER-" + UUID.randomUUID().toString().substring(0, 8), null)), "$.id");
        sessionP1OtherCourse = read(created(p1.owner(), "/api/v1/providers/" + p1.id() + "/courses/" + courseP1Other + "/attendance",
                "{\"heldAt\":\"" + now + "\"}"), "$.id");
    }

    private List<Route> attendanceRoutes() {
        String a = "/api/v1/providers/{p}/courses/{course}/attendance";
        return List.of(
                new Route("GET attendance roster", "GET", a + "/roster", null),
                new Route("GET attendance list", "GET", a, null),
                new Route("POST attendance", "POST", a, "{\"heldAt\":\"2026-03-10T12:30:15Z\"}"),
                new Route("GET attendance", "GET", a + "/{session}", null, true),
                new Route("PUT attendance", "PUT", a + "/{session}", "{\"version\":0,\"heldAt\":\"2026-03-10T12:30:15Z\"}", true),
                new Route("DELETE attendance", "DELETE", a + "/{session}", null, true),
                new Route("GET attendance export", "GET", a + "/export?from=2026-03-10&acknowledgeKvkk=true", null),
                new Route("GET attendance summary", "GET", a + "/summary", null),
                new Route("GET attendance list by student", "GET", a + "?studentId={student}", null),
                new Route("GET student attendance", "GET", "/api/v1/providers/{p}/students/{student}/attendance", null),
                new Route("GET attendance count (provider)", "GET", "/api/v1/providers/{p}/attendance/count", null),
                new Route("GET attendance export (provider)", "GET", "/api/v1/providers/{p}/attendance/export?from=2026-03-10&acknowledgeKvkk=true", null));
    }

    /** The ids of the path; {student} is the student of the provider in the path (so the pair is always consistent). */
    private String attFill(String path, String provider, String course, String session) {
        return attFill(path, provider, course, session, provider.equals(p1.id()) ? studentP1 : studentP2);
    }

    private static String attFill(String path, String provider, String course, String session, String student) {
        return path.replace("{p}", provider).replace("{course}", course).replace("{session}", session).replace("{student}", student);
    }

    private String attendanceSnapshot(Prov p) {
        return agg("select string_agg(to_jsonb(s)::text, '|' order by s.id) from attendance_session s join course c on c.id = s.course_id where c.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(e)::text, '|' order by e.session_id, e.student_id) from attendance_entry e join attendance_session s on s.id = e.session_id "
                + "join course c on c.id = s.course_id where c.provider_id = ?::uuid", p.id());
    }

    @Test
    void attendanceRoutesOnAForeignProviderIdAreRefusedForEveryoneButTheOwnTeam() throws Exception {
        ensureAttendance();
        String before1 = attendanceSnapshot(p1);
        String before2 = attendanceSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", "AttendanceSecretNote");
        Set<String> secrets1 = Set.of(STUDENT_SECRET + "One", "Onefirst", "AttendanceSecretNote");
        List<String> problems = new ArrayList<>();
        for (Route r : attendanceRoutes()) {
            String u2 = attFill(r.path(), p2.id(), p2.courseId(), sessionP2);
            expect(problems, "owner1", r, u2, p1.owner().token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "staff1", r, u2, staff1.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "userA", r, u2, userA.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "admin", r, u2, admin.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "owner2", r, attFill(r.path(), p1.id(), p1.courseId(), sessionP1), p2.owner().token(), 403, "FORBIDDEN", secrets1);
        }
        assertThat(problems).isEmpty();
        assertThat(attendanceSnapshot(p1)).isEqualTo(before1);
        assertThat(attendanceSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void myProviderIdWithAForeignCourseOrSessionIdIs404AndTheOtherSideIsUntouched() throws Exception {
        ensureAttendance();
        String before1 = attendanceSnapshot(p1);
        String before2 = attendanceSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", "AttendanceSecretNote");
        List<String> problems = new ArrayList<>();
        int sessionRoutes = 0;
        for (Route r : attendanceRoutes()) {
            if (r.path().contains("{course}")) {
                // P1's path with P2's course (and P2's session): the course is not P1's.
                String foreignCourse = attFill(r.path(), p1.id(), p2.courseId(), sessionP2);
                expect(problems, "owner1 (foreign course)", r, foreignCourse, p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign course)", r, foreignCourse, staff1.token(), 404, "COURSE_NOT_FOUND", secrets2);
            }
            if (r.path().contains("{student}") && r.path().contains("{course}")) {
                // My provider and course with the other provider's student: the student is not mine.
                String foreignStudent = attFill(r.path(), p1.id(), p1.courseId(), sessionP1, studentP2);
                expect(problems, "owner1 (foreign student)", r, foreignStudent, p1.owner().token(), 404, "STUDENT_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign student)", r, foreignStudent, staff1.token(), 404, "STUDENT_NOT_FOUND", secrets2);
            }
            if (r.name().equals("GET student attendance")) {
                String foreignStudent = attFill(r.path(), p1.id(), p1.courseId(), sessionP1, studentP2);
                expect(problems, "owner1 (foreign student)", r, foreignStudent, p1.owner().token(), 404, "STUDENT_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign student)", r, foreignStudent, staff1.token(), 404, "STUDENT_NOT_FOUND", secrets2);
                // My student with the other provider's course in the query.
                String foreignCourse = attFill(r.path(), p1.id(), p1.courseId(), sessionP1) + "?courseId=" + p2.courseId();
                expect(problems, "owner1 (foreign course filter)", r, foreignCourse, p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets2);
            }
            if (r.name().equals("GET attendance export (provider)")) {
                String foreignCourse = attFill(r.path(), p1.id(), p1.courseId(), sessionP1) + "&courseId=" + p2.courseId();
                expect(problems, "owner1 (foreign course filter)", r, foreignCourse, p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets2);
            }
            if (r.path().contains("{session}")) {
                sessionRoutes++;
                // My course with the other provider's session, and with my own other course's session.
                for (String session : List.of(sessionP2, sessionP1OtherCourse)) {
                    String url = attFill(r.path(), p1.id(), p1.courseId(), session);
                    expect(problems, "owner1 (foreign session)", r, url, p1.owner().token(), 404, "ATTENDANCE_NOT_FOUND", secrets2);
                    expect(problems, "staff1 (foreign session)", r, url, staff1.token(), 404, "ATTENDANCE_NOT_FOUND", secrets2);
                }
                // A session id that does not exist.
                expect(problems, "owner1 (unknown session)", r, attFill(r.path(), p1.id(), p1.courseId(), UUID.randomUUID().toString()),
                        p1.owner().token(), 404, "ATTENDANCE_NOT_FOUND", secrets2);
            }
        }
        assertThat(sessionRoutes).isEqualTo(3);
        assertThat(problems).isEmpty();
        assertThat(attendanceSnapshot(p1)).isEqualTo(before1);
        assertThat(attendanceSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void staffReadsAndAnonymousIs401OnEveryAttendanceRoute() throws Exception {
        ensureAttendance();
        List<String> problems = new ArrayList<>();
        for (Route r : attendanceRoutes()) {
            expect(problems, "anonymous", r, attFill(r.path(), p2.id(), p2.courseId(), sessionP2), null, 401, "UNAUTHENTICATED", Set.of("AttendanceSecretNote"));
        }
        assertThat(problems).isEmpty();
        // Not vacuous: STAFF of P1 reads the list and one yoklama of P1.
        String base = "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/attendance";
        assertThat(send(staff1.token(), "GET", base, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/" + sessionP1, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/summary", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "?studentId=" + studentP1, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/students/" + studentP1 + "/attendance", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/attendance/export?from=2026-03-10&acknowledgeKvkk=true", null).getResponse().getStatus())
                .isEqualTo(200);
    }

    // ---------------------------------------------------------------- dues (M4, doc 33)

    private static final String DUES_NOTE = "DuesSecretNote";
    private String duesCourseP1;
    private String duesCourseP1Other;
    private String duesCourseP2;
    private String duesP1;
    private String duesP1OtherCourse;
    private String duesP2;

    private String paidCourseBody(String name) {
        return courseBody(name, null).replace("\"free\":true", "\"free\":false,\"priceAmount\":100,\"billingPeriod\":\"MONTHLY\"");
    }

    private String duesRecord(Prov p, String course, String student) throws Exception {
        String body = "{\"studentId\":\"" + student + "\",\"period\":\"" + java.time.LocalDate.now() + "\",\"note\":\"" + DUES_NOTE + "\"}";
        return read(created(p.owner(), "/api/v1/providers/" + p.id() + "/courses/" + course + "/dues", body), "$.id");
    }

    private void ensureDues() throws Exception {
        if (duesP1 != null) {
            return;
        }
        ensureStudents();
        duesCourseP1 = read(created(p1.owner(), "/api/v1/providers/" + p1.id() + "/courses", paidCourseBody("DUES-ONE-" + UUID.randomUUID().toString().substring(0, 8))), "$.id");
        duesCourseP1Other = read(created(p1.owner(), "/api/v1/providers/" + p1.id() + "/courses", paidCourseBody("DUES-OTHER-" + UUID.randomUUID().toString().substring(0, 8))), "$.id");
        duesCourseP2 = read(created(p2.owner(), "/api/v1/providers/" + p2.id() + "/courses", paidCourseBody("DUES-TWO-" + UUID.randomUUID().toString().substring(0, 8))), "$.id");
        for (String[] e : List.of(new String[] {p1.id(), studentP1, duesCourseP1}, new String[] {p1.id(), studentP1, duesCourseP1Other},
                new String[] {p2.id(), studentP2, duesCourseP2})) {
            Login owner = e[0].equals(p1.id()) ? p1.owner() : p2.owner();
            created(owner, "/api/v1/providers/" + e[0] + "/students/" + e[1] + "/enrolments", "{\"courseId\":\"" + e[2] + "\"}");
        }
        duesP1 = duesRecord(p1, duesCourseP1, studentP1);
        duesP1OtherCourse = duesRecord(p1, duesCourseP1Other, studentP1);
        duesP2 = duesRecord(p2, duesCourseP2, studentP2);
    }

    private List<Route> duesRoutes() {
        String d = "/api/v1/providers/{p}/courses/{course}/dues";
        String period = java.time.LocalDate.now().toString();
        return List.of(
                new Route("GET dues list", "GET", d, null),
                new Route("POST dues", "POST", d, "{\"studentId\":\"{student}\",\"period\":\"" + period + "\"}"),
                new Route("POST dues bulk", "POST", d + "/bulk", "{\"studentIds\":[\"{student}\"],\"period\":\"" + period + "\"}"),
                new Route("POST dues multi-period", "POST", d + "/multi-period", "{\"studentId\":\"{student}\",\"periods\":[\"" + period + "\"]}"),
                new Route("GET dues students", "GET", d + "/students", null),
                new Route("GET dues", "GET", d + "/{dues}", null, true),
                new Route("PUT dues", "PUT", d + "/{dues}", "{\"version\":0,\"amount\":10.00,\"paidOn\":\"" + period + "\"}", true),
                new Route("POST dues cancel", "POST", d + "/{dues}/cancel", "{\"version\":0,\"reason\":\"x\"}", true),
                new Route("GET dues export (course)", "GET", d + "/export?from=" + period + "&acknowledgeKvkk=true", null),
                new Route("GET dues export (provider)", "GET", "/api/v1/providers/{p}/dues/export?from=" + period + "&acknowledgeKvkk=true", null),
                new Route("GET dues totals", "GET", "/api/v1/providers/{p}/dues/totals", null),
                new Route("GET dues status", "GET", "/api/v1/providers/{p}/dues/status", null),
                new Route("GET dues records", "GET", "/api/v1/providers/{p}/dues/records", null),
                new Route("GET dues reminder", "GET", d + "/reminder", null),
                new Route("PUT dues reminder", "PUT", d + "/reminder", "{\"startDay\":1,\"endDay\":5}"),
                new Route("DELETE dues reminder", "DELETE", d + "/reminder", null),
                new Route("GET student dues", "GET", "/api/v1/providers/{p}/students/{student}/dues", null, true));
    }

    private static String duesUrl(String path, String provider, String course, String dues, String student) {
        return path.replace("{p}", provider).replace("{course}", course).replace("{dues}", dues).replace("{student}", student);
    }

    private static Route duesRoute(Route r, String provider, String course, String dues, String student) {
        return new Route(r.name(), r.method(), r.path(), r.body() == null ? null : duesUrl(r.body(), provider, course, dues, student), r.child());
    }

    private String duesSnapshot(Prov p) {
        return agg("select string_agg(to_jsonb(d)::text, '|' order by d.id) from dues_payment d join course c on c.id = d.course_id where c.provider_id = ?::uuid", p.id());
    }

    @Test
    void duesRoutesOnAForeignProviderIdAreRefusedForEveryoneButTheOwnTeam() throws Exception {
        ensureDues();
        String before1 = duesSnapshot(p1);
        String before2 = duesSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", DUES_NOTE);
        Set<String> secrets1 = Set.of(STUDENT_SECRET + "One", "Onefirst", DUES_NOTE);
        List<String> problems = new ArrayList<>();
        for (Route r0 : duesRoutes()) {
            Route r2 = duesRoute(r0, p2.id(), duesCourseP2, duesP2, studentP2);
            String u2 = duesUrl(r0.path(), p2.id(), duesCourseP2, duesP2, studentP2);
            expect(problems, "owner1", r2, u2, p1.owner().token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "staff1", r2, u2, staff1.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "userA", r2, u2, userA.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "admin", r2, u2, admin.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "owner2", duesRoute(r0, p1.id(), duesCourseP1, duesP1, studentP1), duesUrl(r0.path(), p1.id(), duesCourseP1, duesP1, studentP1),
                    p2.owner().token(), 403, "FORBIDDEN", secrets1);
        }
        assertThat(problems).isEmpty();
        assertThat(duesSnapshot(p1)).isEqualTo(before1);
        assertThat(duesSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void myProviderIdWithAForeignCourseRecordOrStudentIsA404AndTheOtherSideIsUntouched() throws Exception {
        ensureDues();
        String before1 = duesSnapshot(p1);
        String before2 = duesSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", DUES_NOTE);
        List<String> problems = new ArrayList<>();
        int recordRoutes = 0;
        for (Route r0 : duesRoutes()) {
            if (r0.path().contains("{course}")) {
                // P1's path with P2's course: the course is not P1's.
                Route r = duesRoute(r0, p1.id(), duesCourseP2, duesP2, studentP1);
                String url = duesUrl(r0.path(), p1.id(), duesCourseP2, duesP2, studentP1);
                expect(problems, "owner1 (foreign course)", r, url, p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign course)", r, url, staff1.token(), 404, "COURSE_NOT_FOUND", secrets2);
            }
            if (r0.path().contains("{dues}")) {
                recordRoutes++;
                // My course with the other provider's record, with my own other course's record, and with an unknown id.
                for (String dues : List.of(duesP2, duesP1OtherCourse, UUID.randomUUID().toString())) {
                    Route r = duesRoute(r0, p1.id(), duesCourseP1, dues, studentP1);
                    String url = duesUrl(r0.path(), p1.id(), duesCourseP1, dues, studentP1);
                    expect(problems, "owner1 (foreign record)", r, url, p1.owner().token(), 404, "DUES_NOT_FOUND", secrets2);
                    expect(problems, "staff1 (foreign record)", r, url, staff1.token(), 404, "DUES_NOT_FOUND", secrets2);
                }
            }
            if (r0.name().equals("GET student dues")) {
                Route r = duesRoute(r0, p1.id(), duesCourseP1, duesP1, studentP2);
                String url = duesUrl(r0.path(), p1.id(), duesCourseP1, duesP1, studentP2);
                expect(problems, "owner1 (foreign student)", r, url, p1.owner().token(), 404, "STUDENT_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign student)", r, url, staff1.token(), 404, "STUDENT_NOT_FOUND", secrets2);
            }
        }
        // A foreign student in a body of my own course: the same answer as an unknown one.
        String own = "/api/v1/providers/" + p1.id() + "/courses/" + duesCourseP1 + "/dues";
        MvcResult foreignStudent = send(p1.owner().token(), "POST", own,
                "{\"studentId\":\"" + studentP2 + "\",\"period\":\"" + java.time.LocalDate.now() + "\"}");
        assertThat(foreignStudent.getResponse().getStatus()).isEqualTo(400);
        assertThat(foreignStudent.getResponse().getContentAsString()).contains("STUDENT_NOT_ENROLLED").doesNotContain(STUDENT_SECRET + "Two");
        // The totals of a foreign course.
        MvcResult totals = send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/dues/totals?courseId=" + duesCourseP2, null);
        assertThat(totals.getResponse().getStatus()).isEqualTo(404);
        assertThat(totals.getResponse().getContentAsString()).contains("COURSE_NOT_FOUND");
        // The paid-until view of a foreign course.
        MvcResult status = send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/dues/status?courseId=" + duesCourseP2, null);
        assertThat(status.getResponse().getStatus()).isEqualTo(404);
        assertThat(status.getResponse().getContentAsString()).contains("COURSE_NOT_FOUND").doesNotContain(STUDENT_SECRET + "Two");
        assertThat(recordRoutes).isEqualTo(3);
        assertThat(problems).isEmpty();
        assertThat(duesSnapshot(p1)).isEqualTo(before1);
        assertThat(duesSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void staffReadsAndAnonymousIs401OnEveryDuesRoute() throws Exception {
        ensureDues();
        List<String> problems = new ArrayList<>();
        for (Route r0 : duesRoutes()) {
            expect(problems, "anonymous", duesRoute(r0, p2.id(), duesCourseP2, duesP2, studentP2), duesUrl(r0.path(), p2.id(), duesCourseP2, duesP2, studentP2), null, 401,
                    "UNAUTHENTICATED", Set.of(DUES_NOTE));
        }
        assertThat(problems).isEmpty();
        // Not vacuous: STAFF of P1 reads the list, one record, the history and the totals of P1.
        String base = "/api/v1/providers/" + p1.id();
        assertThat(send(staff1.token(), "GET", base + "/courses/" + duesCourseP1 + "/dues", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/courses/" + duesCourseP1 + "/dues/" + duesP1, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/students/" + studentP1 + "/dues", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/dues/totals", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/dues/status", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", base + "/courses/" + duesCourseP1 + "/dues/reminder", null).getResponse().getStatus()).isEqualTo(200);
    }

    // ---------------------------------------------------------------- equipment (M5 + M2, doc 34)

    private static final String EQUIPMENT_NOTE = "EquipSecretNote";
    private String equipItemP1;
    private String equipItemP1Other;
    private String equipLoanP1;
    private String equipLoanP1Other;
    private String equipItemP2;
    private String equipLoanP2;

    private String equipItem(Prov p, String name) throws Exception {
        return read(created(p.owner(), "/api/v1/providers/" + p.id() + "/equipment",
                "{\"name\":\"" + name + "\",\"quantity\":10,\"note\":\"" + EQUIPMENT_NOTE + "\"}"), "$.id");
    }

    private String equipLoan(Prov p, String item, String student) throws Exception {
        return read(created(p.owner(), "/api/v1/providers/" + p.id() + "/equipment/" + item + "/loans",
                "{\"returnable\":true,\"note\":\"" + EQUIPMENT_NOTE + "\",\"students\":[{\"studentId\":\"" + student + "\",\"quantity\":1}]}"), "$.loans[0].id");
    }

    private void ensureEquipment() throws Exception {
        if (equipItemP1 != null) {
            return;
        }
        ensureStudents();
        equipItemP1 = equipItem(p1, "EquipOne");
        equipItemP1Other = equipItem(p1, "EquipOneOther");
        equipItemP2 = equipItem(p2, "EquipTwo");
        equipLoanP1 = equipLoan(p1, equipItemP1, studentP1);
        equipLoanP1Other = equipLoan(p1, equipItemP1Other, studentP1);
        equipLoanP2 = equipLoan(p2, equipItemP2, studentP2);
    }

    private List<Route> equipmentRoutes() {
        String e = "/api/v1/providers/{p}/equipment";
        return List.of(
                new Route("GET equipment list", "GET", e, null),
                new Route("POST equipment", "POST", e, "{\"name\":\"IdorNew\",\"quantity\":1}"),
                new Route("GET equipment", "GET", e + "/{item}", null, true),
                new Route("PUT equipment", "PUT", e + "/{item}", "{\"version\":0,\"name\":\"Hacked\"}", true),
                new Route("DELETE equipment", "DELETE", e + "/{item}", null, true),
                new Route("POST equipment increase", "POST", e + "/{item}/increase", "{\"quantity\":1}", true),
                new Route("POST equipment adjustments", "POST", e + "/{item}/adjustments", "{\"delta\":-1,\"reason\":\"LOST\"}", true),
                new Route("GET equipment history", "GET", e + "/{item}/history", null, true),
                new Route("GET equipment loans", "GET", e + "/{item}/loans", null, true),
                new Route("POST equipment give", "POST", e + "/{item}/loans",
                        "{\"returnable\":true,\"students\":[{\"studentId\":\"{student}\",\"quantity\":1}]}", true),
                new Route("POST equipment give course", "POST", e + "/{item}/loans/course",
                        "{\"courseId\":\"" + UUID.randomUUID() + "\",\"quantity\":1,\"returnable\":true}", true),
                new Route("POST equipment return", "POST", e + "/{item}/loans/{loan}/return", "{\"quantity\":1,\"condition\":\"SAGLAM\"}", true),
                new Route("GET equipment overdue", "GET", e + "/overdue", null),
                new Route("GET equipment loans (kurum)", "GET", e + "/loans", null),
                new Route("GET student equipment", "GET", "/api/v1/providers/{p}/students/{student}/equipment", null, true),
                new Route("GET equipment export", "GET", e + "/export?acknowledgeKvkk=true", null),
                new Route("GET equipment template", "GET", e + "/import/template", null),
                new Route("POST equipment import confirm", "POST", e + "/import/confirm",
                        "{\"checkToken\":\"x\",\"rows\":[{\"line\":2,\"name\":\"IdorNew\",\"quantity\":1,\"skip\":false}]}"));
    }

    private static String equipUrl(String path, String provider, String item, String loan, String student) {
        return path.replace("{p}", provider).replace("{item}", item).replace("{loan}", loan).replace("{student}", student);
    }

    private static Route equipRoute(Route r, String provider, String item, String loan, String student) {
        return new Route(r.name(), r.method(), r.path(), r.body() == null ? null : equipUrl(r.body(), provider, item, loan, student), r.child());
    }

    private String equipmentSnapshot(Prov p) {
        return agg("select string_agg(to_jsonb(i)::text, '|' order by i.id) from equipment_item i where i.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(l)::text, '|' order by l.id) from equipment_loan l join equipment_item i on i.id = l.item_id where i.provider_id = ?::uuid", p.id())
                + agg("select string_agg(to_jsonb(a)::text, '|' order by a.id) from equipment_adjustment a join equipment_item i on i.id = a.item_id where i.provider_id = ?::uuid", p.id());
    }

    private MvcResult sendCheck(String token, Prov p) throws Exception {
        org.springframework.mock.web.MockMultipartFile file = new org.springframework.mock.web.MockMultipartFile("file", "a.csv", "text/csv",
                "Malzeme tipi;Adet\nIdorNew;1\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/v1/providers/" + p.id() + "/equipment/import/check").file(file);
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(b).andReturn();
    }

    @Test
    void equipmentRoutesOnAForeignProviderIdAreRefusedForEveryoneButTheOwnTeam() throws Exception {
        ensureEquipment();
        String before1 = equipmentSnapshot(p1);
        String before2 = equipmentSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", EQUIPMENT_NOTE, "EquipTwo");
        Set<String> secrets1 = Set.of(STUDENT_SECRET + "One", "Onefirst", EQUIPMENT_NOTE, "EquipOne");
        List<String> problems = new ArrayList<>();
        for (Route r0 : equipmentRoutes()) {
            Route r2 = equipRoute(r0, p2.id(), equipItemP2, equipLoanP2, studentP2);
            String u2 = equipUrl(r0.path(), p2.id(), equipItemP2, equipLoanP2, studentP2);
            expect(problems, "owner1", r2, u2, p1.owner().token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "staff1", r2, u2, staff1.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "userA", r2, u2, userA.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "admin", r2, u2, admin.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "owner2", equipRoute(r0, p1.id(), equipItemP1, equipLoanP1, studentP1), equipUrl(r0.path(), p1.id(), equipItemP1, equipLoanP1, studentP1),
                    p2.owner().token(), 403, "FORBIDDEN", secrets1);
        }
        // The upload check (multipart) is refused the same way.
        for (String[] who : List.of(new String[] {"owner1", p1.owner().token()}, new String[] {"staff1", staff1.token()}, new String[] {"userA", userA.token()},
                new String[] {"admin", admin.token()})) {
            int status = sendCheck(who[1], p2).getResponse().getStatus();
            if (status != 403) {
                problems.add(who[0] + " -> POST equipment import check: expected 403 but got " + status);
            }
        }
        if (sendCheck(p2.owner().token(), p1).getResponse().getStatus() != 403) {
            problems.add("owner2 -> POST equipment import check on P1: expected 403");
        }
        assertThat(problems).isEmpty();
        assertThat(equipmentSnapshot(p1)).isEqualTo(before1);
        assertThat(equipmentSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void myProviderIdWithAForeignItemLoanOrStudentIsA404AndTheOtherSideIsUntouched() throws Exception {
        ensureEquipment();
        String before1 = equipmentSnapshot(p1);
        String before2 = equipmentSnapshot(p2);
        Set<String> secrets2 = Set.of(STUDENT_SECRET + "Two", "Twofirst", EQUIPMENT_NOTE, "EquipTwo");
        String courseP2 = jdbc.queryForObject("select id::text from course where provider_id = ?::uuid limit 1", String.class, p2.id());
        List<String> problems = new ArrayList<>();
        int itemRoutes = 0;
        for (Route r0 : equipmentRoutes()) {
            if (r0.path().contains("{item}")) {
                itemRoutes++;
                // P1's path with P2's item, and with an unknown id.
                for (String item : List.of(equipItemP2, UUID.randomUUID().toString())) {
                    Route r = equipRoute(r0, p1.id(), item, equipLoanP2, studentP1);
                    String url = equipUrl(r0.path(), p1.id(), item, equipLoanP2, studentP1);
                    expect(problems, "owner1 (foreign item)", r, url, p1.owner().token(), 404, "EQUIPMENT_NOT_FOUND", secrets2);
                    expect(problems, "staff1 (foreign item)", r, url, staff1.token(), 404, "EQUIPMENT_NOT_FOUND", secrets2);
                }
            }
            if (r0.path().contains("{loan}")) {
                // My item with the other provider's loan, with the loan of my other item, and with an unknown id.
                for (String loan : List.of(equipLoanP2, equipLoanP1Other, UUID.randomUUID().toString())) {
                    Route r = equipRoute(r0, p1.id(), equipItemP1, loan, studentP1);
                    String url = equipUrl(r0.path(), p1.id(), equipItemP1, loan, studentP1);
                    expect(problems, "owner1 (foreign loan)", r, url, p1.owner().token(), 404, "EQUIPMENT_LOAN_NOT_FOUND", secrets2);
                    expect(problems, "staff1 (foreign loan)", r, url, staff1.token(), 404, "EQUIPMENT_LOAN_NOT_FOUND", secrets2);
                }
            }
            if (r0.name().equals("GET student equipment")) {
                Route r = equipRoute(r0, p1.id(), equipItemP1, equipLoanP1, studentP2);
                String url = equipUrl(r0.path(), p1.id(), equipItemP1, equipLoanP1, studentP2);
                expect(problems, "owner1 (foreign student)", r, url, p1.owner().token(), 404, "STUDENT_NOT_FOUND", secrets2);
                expect(problems, "staff1 (foreign student)", r, url, staff1.token(), 404, "STUDENT_NOT_FOUND", secrets2);
            }
            if (r0.name().equals("POST equipment give")) {
                // My item, another provider's student in the body: the same answer as an unknown student.
                Route r = equipRoute(r0, p1.id(), equipItemP1, equipLoanP1, studentP2);
                String url = equipUrl(r0.path(), p1.id(), equipItemP1, equipLoanP1, studentP2);
                expect(problems, "owner1 (foreign student in body)", r, url, p1.owner().token(), 404, "STUDENT_NOT_FOUND", secrets2);
            }
            if (r0.name().equals("POST equipment give course")) {
                // The course of another provider.
                Route r = new Route(r0.name(), r0.method(), r0.path(), "{\"courseId\":\"" + courseP2 + "\",\"quantity\":1,\"returnable\":true}", true);
                String url = equipUrl(r0.path(), p1.id(), equipItemP1, equipLoanP1, studentP1);
                expect(problems, "owner1 (foreign course)", r, url, p1.owner().token(), 404, "COURSE_NOT_FOUND", secrets2);
            }
        }
        assertThat(itemRoutes).isEqualTo(10);
        assertThat(problems).isEmpty();
        assertThat(equipmentSnapshot(p1)).isEqualTo(before1);
        assertThat(equipmentSnapshot(p2)).isEqualTo(before2);
    }

    @Test
    void staffReadsAndAnonymousIs401OnEveryEquipmentRoute() throws Exception {
        ensureEquipment();
        List<String> problems = new ArrayList<>();
        for (Route r0 : equipmentRoutes()) {
            expect(problems, "anonymous", equipRoute(r0, p2.id(), equipItemP2, equipLoanP2, studentP2), equipUrl(r0.path(), p2.id(), equipItemP2, equipLoanP2, studentP2), null,
                    401, "UNAUTHENTICATED", Set.of(EQUIPMENT_NOTE, "EquipTwo"));
        }
        assertThat(sendCheck(null, p2).getResponse().getStatus()).isEqualTo(401);
        assertThat(problems).isEmpty();
        // Not vacuous: STAFF of P1 reads the list, one item, the loans, the student's equipment and downloads the template and the export.
        String base = "/api/v1/providers/" + p1.id();
        for (String url : List.of(base + "/equipment", base + "/equipment/" + equipItemP1, base + "/equipment/" + equipItemP1 + "/loans", base + "/equipment/overdue",
                base + "/equipment/" + equipItemP1 + "/history", base + "/students/" + studentP1 + "/equipment", base + "/equipment/import/template",
                base + "/equipment/export?acknowledgeKvkk=true")) {
            assertThat(send(staff1.token(), "GET", url, null).getResponse().getStatus()).as(url).isEqualTo(200);
        }
    }

    // ---------------------------------------------------------------- course joins (M6, doc 31)

    private String codeP1;
    private String codeP2;
    private String joinP1; // user A's pending join in P1's course
    private String joinP2; // user B's pending join in P2's course

    private static final String JOIN_SECRET = "JoinSecretLastName";

    private String joinBody(String code, String tag) {
        return "{\"code\":\"" + code + "\",\"student\":{\"firstName\":\"" + tag + "first\",\"lastName\":\"" + JOIN_SECRET + tag + "\",\"birthDate\":\""
                + java.time.LocalDate.now().minusYears(10).minusDays(40) + "\",\"gender\":\"FEMALE\"},"
                + "\"guardian\":{\"firstName\":\"Gfirst\",\"lastName\":\"Glast\",\"phone\":\"0532 123 45 67\",\"relationship\":\"MOTHER\"},"
                + "\"consents\":{\"privacyNoticeVersion\":\"2026-12-01\",\"guardianVersion\":\"2026-12-01\",\"guardianConsent\":true}}";
    }

    private String expiry() {
        return java.time.Instant.now().plus(java.time.Duration.ofDays(10)).toString();
    }

    private void ensureJoins() throws Exception {
        if (joinP1 != null) {
            return;
        }
        for (Prov p : List.of(p1, p2)) {
            MvcResult put = send(p.owner().token(), "PUT", "/api/v1/providers/" + p.id() + "/courses/" + p.courseId() + "/join-code", "{\"expiresAt\":\"" + expiry() + "\"}");
            assertThat(put.getResponse().getStatus()).as(put.getResponse().getContentAsString()).isEqualTo(200);
            String code = read(put.getResponse().getContentAsString(), "$.code");
            if (p == p1) {
                codeP1 = code;
            } else {
                codeP2 = code;
            }
        }
        joinP1 = read(created(userA, "/api/v1/accounts/" + userA.accountId() + "/course-joins", joinBody(codeP1, "One")), "$.id");
        joinP2 = read(created(userB, "/api/v1/accounts/" + userB.accountId() + "/course-joins", joinBody(codeP2, "Two")), "$.id");
    }

    /** Provider-side routes: {course} and {join} are children of the provider. */
    private List<Route> joinProviderRoutes() {
        String p = "/api/v1/providers/{p}";
        return List.of(
                new Route("GET join-code", "GET", p + "/courses/{course}/join-code", null, true),
                new Route("PUT join-code", "PUT", p + "/courses/{course}/join-code", "{\"expiresAt\":\"" + expiry() + "\",\"enabled\":false}", true),
                new Route("POST join-code/renew", "POST", p + "/courses/{course}/join-code/renew", null, true),
                new Route("GET course-joins", "GET", p + "/course-joins", null),
                new Route("GET course-joins of a course", "GET", p + "/course-joins?courseId={course}", null, true),
                new Route("GET course-joins/count", "GET", p + "/course-joins/count", null),
                new Route("GET course-joins/count of a course", "GET", p + "/course-joins/count?courseId={course}", null, true),
                new Route("GET course-join", "GET", p + "/course-joins/{join}", null, true),
                new Route("POST course-join/accept", "POST", p + "/course-joins/{join}/accept", null, true),
                new Route("POST course-join/reject", "POST", p + "/course-joins/{join}/reject", "{\"reason\":\"Intruder\"}", true));
    }

    /** Account-side routes. The lookup and the create take a code in the body, so a foreign account id is the only id to try. */
    private List<Route> joinAccountRoutes() {
        String a = "/api/v1/accounts/{a}/course-joins";
        return List.of(
                new Route("POST lookup", "POST", a + "/lookup", "{\"code\":\"{code}\"}"),
                new Route("POST course-join", "POST", a, "{code}"),
                new Route("GET my course-joins", "GET", a, null),
                new Route("GET my course-join", "GET", a + "/{join}", null, true),
                new Route("POST my course-join/withdraw", "POST", a + "/{join}/withdraw", null, true));
    }

    private String joinFill(String path, String accountId, String providerId, Prov p, String join) {
        return path.replace("{a}", accountId).replace("{p}", providerId).replace("{course}", p.courseId()).replace("{join}", join);
    }

    private String joinSnapshot() {
        return agg("select coalesce(string_agg(to_jsonb(j)::text, '|' order by j.id), '') from course_join j where course_id in (?::uuid, ?::uuid)", p1.courseId(), p2.courseId())
                + agg("select coalesce(string_agg(to_jsonb(c)::text, '|' order by c.id), '') from course_join_code c where course_id in (?::uuid, ?::uuid)", p1.courseId(), p2.courseId())
                + agg("select count(*)::text from student s where s.provider_id in (?::uuid, ?::uuid)", p1.id(), p2.id());
    }

    private String agg(String sql, String id1, String id2) {
        return String.valueOf(jdbc.queryForObject(sql, String.class, id1, id2));
    }

    @Test
    void joinRoutesOnAForeignProviderIdAreRefusedForEveryoneButTheOwnTeamAndNothingChanges() throws Exception {
        ensureJoins();
        String before = joinSnapshot();
        Set<String> secrets2 = Set.of(codeP2, JOIN_SECRET + "Two", "Twofirst");
        Set<String> secrets1 = Set.of(codeP1, JOIN_SECRET + "One", "Onefirst");
        List<String> problems = new ArrayList<>();
        for (Route r : joinProviderRoutes()) {
            String u2 = joinFill(r.path(), userB.accountId(), p2.id(), p2, joinP2);
            expect(problems, "owner1", r, u2, p1.owner().token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "staff1", r, u2, staff1.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "userA", r, u2, userA.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "admin", r, u2, admin.token(), 403, "FORBIDDEN", secrets2);
            expect(problems, "owner2", r, joinFill(r.path(), userA.accountId(), p1.id(), p1, joinP1), p2.owner().token(), 403, "FORBIDDEN", secrets1);
            expect(problems, "anonymous", r, u2, null, 401, "UNAUTHENTICATED", secrets2);
        }
        assertThat(problems).isEmpty();
        assertThat(joinSnapshot()).isEqualTo(before);
    }

    @Test
    void myProviderIdWithAForeignCourseOrJoinIdIs404AndTheOtherSideIsUntouched() throws Exception {
        ensureJoins();
        String before = joinSnapshot();
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (Route r : joinProviderRoutes()) {
            if (!r.child()) {
                continue;
            }
            // P1's path with P2's course and join ids: 404 for the owner and for STAFF.
            String url = r.path().replace("{p}", p1.id()).replace("{course}", p2.courseId()).replace("{join}", joinP2);
            String code = r.path().contains("{join}") ? "JOIN_NOT_FOUND" : "COURSE_NOT_FOUND";
            expect(problems, "owner1 (foreign id)", r, url, p1.owner().token(), 404, code, Set.of(codeP2, JOIN_SECRET + "Two", "Twofirst"));
            expect(problems, "staff1 (foreign id)", r, url, staff1.token(), 404, code, Set.of(codeP2, JOIN_SECRET + "Two", "Twofirst"));
            checked++;
        }
        assertThat(checked).isGreaterThan(5);
        assertThat(problems).isEmpty();
        assertThat(joinSnapshot()).isEqualTo(before);
        // Not vacuous: the own team reads its own join and code.
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/course-joins/" + joinP1, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "GET", "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/join-code", null).getResponse().getStatus()).isEqualTo(200);
        assertThat(send(p1.owner().token(), "GET", "/api/v1/providers/" + p1.id() + "/course-joins", null).getResponse().getContentAsString()).doesNotContain(JOIN_SECRET + "Two");
    }

    @Test
    void joinRoutesOnAnotherAccountIdAreRefusedAndAForeignJoinIdUnderMyOwnAccountIs404() throws Exception {
        ensureJoins();
        String before = joinSnapshot();
        List<String> problems = new ArrayList<>();
        Set<String> secrets = Set.of(codeP2, JOIN_SECRET + "Two", "Twofirst", userB.email());
        for (Route r : joinAccountRoutes()) {
            String body = r.body() == null ? null : r.body().replace("{code}", codeP2).replace("{a}", userB.accountId());
            if ("{code}".equals(r.body())) {
                body = joinBody(codeP2, "Intruder");
            }
            Route filled = new Route(r.name(), r.method(), r.path(), body, r.child());
            String url = joinFill(r.path(), userB.accountId(), p2.id(), p2, joinP2);
            expect(problems, "userA", filled, url, userA.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "admin", filled, url, admin.token(), 403, "FORBIDDEN", secrets);
            expect(problems, "anonymous", filled, url, null, 401, "UNAUTHENTICATED", secrets);
        }
        // My own account id with B's join id: 404, the same answer as for a random id.
        for (String suffix : List.of("", "/withdraw")) {
            String method = suffix.isEmpty() ? "GET" : "POST";
            MvcResult foreign = send(userA.token(), method, "/api/v1/accounts/" + userA.accountId() + "/course-joins/" + joinP2 + suffix, null);
            MvcResult random = send(userA.token(), method, "/api/v1/accounts/" + userA.accountId() + "/course-joins/" + UUID.randomUUID() + suffix, null);
            assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
            assertThat(foreign.getResponse().getContentAsString()).isEqualTo(random.getResponse().getContentAsString()).doesNotContain(JOIN_SECRET);
        }
        assertThat(problems).isEmpty();
        assertThat(joinSnapshot()).isEqualTo(before);
        // My own list never holds B's join.
        String mine = send(userA.token(), "GET", "/api/v1/accounts/" + userA.accountId() + "/course-joins", null).getResponse().getContentAsString();
        assertThat(mine).contains(joinP1).doesNotContain(joinP2).doesNotContain(JOIN_SECRET + "Two");
    }

    @Test
    void anAccountOrProviderIdInAJoinBodyIsAnUnknownField() throws Exception {
        ensureJoins();
        String before = joinSnapshot();
        for (String extra : List.of("\"accountId\":\"" + userB.accountId() + "\"", "\"providerId\":\"" + p2.id() + "\"", "\"courseId\":\"" + p2.courseId() + "\"")) {
            String body = joinBody(codeP1, "Extra").replaceFirst("\\{", "{" + extra.replace("\\", "\\\\") + ",");
            MvcResult r = send(userA.token(), "POST", "/api/v1/accounts/" + userA.accountId() + "/course-joins", body);
            assertThat(r.getResponse().getStatus()).as(extra).isEqualTo(400);
        }
        assertThat(joinSnapshot()).isEqualTo(before);
    }

    // ---------------------------------------------------------------- 6. no token

    @Test
    void noTokenIs401OnEveryNonPublicRoute() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Route r : accountRoutes()) {
            expect(problems, "anonymous", r, r.path().replace("{a}", userB.accountId()).replace("{ident}", bIdentityId).replace("{app}", p2.applicationId()), null, 401, "UNAUTHENTICATED", Set.of(userB.email()));
        }
        for (Route r : providerRoutes()) {
            expect(problems, "anonymous", r, fill(r.path(), p2.id(), p2, p2.owner().accountId()), null, 401, "UNAUTHENTICATED", p2.markers());
        }
        for (Route r : settingsRoutes()) {
            expect(problems, "anonymous", r, settingsFill(r.path(), userB.accountId(), UUID.randomUUID().toString()), null, 401, "UNAUTHENTICATED", Set.of(userB.email()));
        }
        for (Route r : savedRoutes()) {
            expect(problems, "anonymous", r, savedFill(r.path(), userB.accountId(), p2.courseId()), null, 401, "UNAUTHENTICATED", Set.of(userB.email()));
        }
        ensureSpaces();
        for (Route r : spaceAccountRoutes()) {
            expect(problems, "anonymous", r, spaceFill(r.path(), userB.accountId(), p2.id(), p2.courseId(), space2), null, 401, "UNAUTHENTICATED", space2.markers());
        }
        for (Route r : spaceProviderRoutes()) {
            expect(problems, "anonymous", r, spaceFill(r.path(), userB.accountId(), p2.id(), p2.courseId(), space2), null, 401, "UNAUTHENTICATED", space2.markers());
        }
        ensureChats();
        for (Route r : chatAccountRoutes()) {
            expect(problems, "anonymous", r, chatFill(r.path(), userB.accountId(), p2.id(), p2.applicationId(), chat2), null, 401, "UNAUTHENTICATED", chat2.markers());
        }
        for (Route r : chatProviderRoutes()) {
            expect(problems, "anonymous", r, chatFill(r.path(), userB.accountId(), p2.id(), p2.applicationId(), chat2), null, 401, "UNAUTHENTICATED", chat2.markers());
        }
        expect(problems, "anonymous", new Route("POST provider", "POST", "/api/v1/providers", providerBody("CLUB", "Anonymous")),
                "/api/v1/providers", null, 401, "UNAUTHENTICATED", Set.of());
        expect(problems, "anonymous", new Route("POST accept invitation", "POST", "/api/v1/provider-invitations/accept", "{\"token\":\"x\"}"),
                "/api/v1/provider-invitations/accept", null, 401, "UNAUTHENTICATED", Set.of());
        for (String ref : List.of("/cities", "/cities/1/districts", "/districts/1/neighborhoods", "/course-types", "/branch-categories", "/branches",
                "/branches/1", "/disability-types", "/lesson-formats")) {
            MvcResult res = send(null, "GET", "/api/v1/reference" + ref, null);
            // Reference data is public since 2026-12-05 (doc 14): no owner, read only.
            int status = res.getResponse().getStatus();
            if (status != 200 && status != 404) {
                problems.add("anonymous -> GET reference" + ref + ": expected 200 or 404 but got " + status);
            }
        }
        // The store notification URL is public (docs/27): no token; a body that is not signed by Apple is a 400, never data.
        int storeStatus = send(null, "POST", "/api/v1/store/apple/notifications", "{\"signedPayload\":\"a.b.c\"}").getResponse().getStatus();
        if (storeStatus != 400 && storeStatus != 503) {
            problems.add("anonymous -> POST store/apple/notifications: expected 400 or 503 but got " + storeStatus);
        }
        // The legal versions are public (docs/26): no owner, read only.
        int legalStatus = send(null, "GET", "/api/v1/legal/versions", null).getResponse().getStatus();
        if (legalStatus != 200) {
            problems.add("anonymous -> GET legal/versions: expected 200 but got " + legalStatus);
        }
        // Apple sign-in on Android (docs/13): public. A made-up handoff code is 401 INVALID_APPLE_HANDOFF (not UNAUTHENTICATED), the callback with a bad state is a plain 400.
        MvcResult handoff = send(null, "POST", "/api/v1/auth/apple/handoff", "{\"handoff\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\",\"rawNonce\":\"x\"}");
        if (handoff.getResponse().getStatus() != 401 || !handoff.getResponse().getContentAsString().contains("INVALID_APPLE_HANDOFF")) {
            problems.add("anonymous -> POST auth/apple/handoff: expected 401 INVALID_APPLE_HANDOFF but got " + handoff.getResponse().getStatus());
        }
        int callbackStatus = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/apple/android-callback")
                .contentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED).param("state", "x")).andReturn().getResponse().getStatus();
        if (callbackStatus != 400) {
            problems.add("anonymous -> POST auth/apple/android-callback: expected 400 but got " + callbackStatus);
        }
        assertThat(problems).isEmpty();
    }

    @Test
    void aGarbageTokenIs401AndNeverData() throws Exception {
        MvcResult r = send("not-a-token", "GET", "/api/v1/accounts/" + userB.accountId(), null);
        assertThat(r.getResponse().getStatus()).isEqualTo(401);
        assertThat(r.getResponse().getContentAsString()).doesNotContain(userB.email());
    }

    // ---------------------------------------------------------------- 7. pictures (doc 25)

    /** A picture route: {@code upload} routes take a multipart file, the others JSON or nothing. */
    private record ImgRoute(String name, String method, String path, boolean upload, String body) {
    }

    private List<ImgRoute> imageRoutes() {
        String p = "/api/v1/providers/{p}";
        String order = "{\"imageIds\":[]}";
        return List.of(
                new ImgRoute("PUT logo", "PUT", p + "/logo", true, null),
                new ImgRoute("DELETE logo", "DELETE", p + "/logo", false, null),
                new ImgRoute("POST course photo", "POST", p + "/courses/{course}/photos", true, null),
                new ImgRoute("DELETE course photo", "DELETE", p + "/courses/{course}/photos/{img}", false, null),
                new ImgRoute("PUT course photo order", "PUT", p + "/courses/{course}/photos/order", false, order),
                new ImgRoute("POST venue photo", "POST", p + "/locations/{loc}/photos", true, null),
                new ImgRoute("DELETE venue photo", "DELETE", p + "/locations/{loc}/photos/{img}", false, null),
                new ImgRoute("PUT venue photo order", "PUT", p + "/locations/{loc}/photos/order", false, order));
    }

    private String courseImageId;
    private String locationImageId;
    private String logoImageId;

    /** One picture on P2's course, one on P2's venue, a logo for P2 (rows only: the routes under test never reach a file). */
    private void ensureImages() {
        if (courseImageId != null) {
            return;
        }
        courseImageId = insertImage("COURSE_PHOTO", p2.id(), p2.courseId(), null);
        locationImageId = insertImage("LOCATION_PHOTO", p2.id(), null, p2.locationId());
        logoImageId = insertImage("PROVIDER_LOGO", p2.id(), null, null);
    }

    private String insertImage(String kind, String providerId, String courseId, String locationId) {
        String id = UUID.randomUUID().toString();
        jdbc.update("insert into image (id, kind, provider_id, course_id, location_id, width, height, base_key, content_type) "
                + "values (?::uuid, ?, ?::uuid, ?::uuid, ?::uuid, 10, 10, ?, 'image/jpeg')", id, kind, providerId, courseId, locationId, "img/" + UUID.randomUUID());
        return id;
    }

    private String imageSnapshot() {
        return String.valueOf(jdbc.queryForObject("select coalesce(string_agg(to_jsonb(i)::text, '|' order by i.id), '') from image i", String.class))
                + jdbc.queryForObject("select count(*) from image_deletion", Integer.class);
    }

    private static String imgFill(String path, String providerId, Prov children, String imageId) {
        return path.replace("{p}", providerId).replace("{course}", children.courseId()).replace("{loc}", children.locationId()).replace("{img}", imageId);
    }

    private MvcResult sendImage(String token, ImgRoute r, String url) throws Exception {
        if (r.upload()) {
            var b = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(HttpMethod.valueOf(r.method()), url)
                    .file(new org.springframework.mock.web.MockMultipartFile("file", "p.jpg", "image/jpeg",
                            com.kursbul.api.support.TestImages.jpeg(com.kursbul.api.support.TestImages.quadrants(64, 48))));
            if (token != null) {
                b.header("Authorization", "Bearer " + token);
            }
            return mvc.perform(b).andReturn();
        }
        return send(token, r.method(), url, r.body());
    }

    private void expectImage(List<String> problems, String who, ImgRoute r, String url, String token, int status, String code) throws Exception {
        MvcResult res = sendImage(token, r, url);
        String body = res.getResponse().getContentAsString();
        String label = who + " -> " + r.name() + " " + r.method() + " " + url;
        if (res.getResponse().getStatus() != status) {
            problems.add(label + ": expected " + status + " but got " + res.getResponse().getStatus() + " " + body);
        } else if (code != null && !body.contains("\"code\":\"" + code + "\"")) {
            problems.add(label + ": expected code " + code + " but got " + body);
        }
        for (String secret : p2.markers()) {
            if (body.contains(secret)) {
                problems.add(label + ": the answer leaks " + secret);
            }
        }
    }

    @Test
    void outsidersOnAForeignProviderIdAreRefusedOnEveryPictureRoute() throws Exception {
        ensureImages();
        String before = imageSnapshot();
        List<String> problems = new ArrayList<>();
        for (ImgRoute r : imageRoutes()) {
            expectImage(problems, "owner1", r, imgFill(r.path(), p2.id(), p2, courseImageId), p1.owner().token(), 403, "FORBIDDEN");
            expectImage(problems, "staff1", r, imgFill(r.path(), p2.id(), p2, courseImageId), staff1.token(), 403, "FORBIDDEN");
            expectImage(problems, "userA", r, imgFill(r.path(), p2.id(), p2, courseImageId), userA.token(), 403, "FORBIDDEN");
            expectImage(problems, "owner2", r, imgFill(r.path(), p1.id(), p1, courseImageId), p2.owner().token(), 403, "FORBIDDEN");
            expectImage(problems, "admin-less random provider", r, imgFill(r.path(), UUID.randomUUID().toString(), p2, courseImageId), p1.owner().token(), 403, "FORBIDDEN");
        }
        assertThat(problems).isEmpty();
        assertThat(imageSnapshot()).isEqualTo(before);
    }

    @Test
    void myProviderIdWithAForeignCourseVenueOrPictureIdIs404OrRefusedAndTheOtherSideIsUntouched() throws Exception {
        ensureImages();
        String before = imageSnapshot();
        List<String> problems = new ArrayList<>();
        // P1 in the path with P2's course / venue: 404 on every route that names one.
        for (ImgRoute r : imageRoutes()) {
            if (r.path().contains("{course}") || r.path().contains("{loc}")) {
                expectImage(problems, "owner1", r, imgFill(r.path(), p1.id(), p2, courseImageId), p1.owner().token(), 404, null);
            }
        }
        // P1's own course and venue with P2's picture id: 404 (delete) and a refused order (the ids are not mine).
        String ownCourse = "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/photos/";
        String ownVenue = "/api/v1/providers/" + p1.id() + "/locations/" + p1.locationId() + "/photos/";
        for (String url : List.of(ownCourse + courseImageId, ownCourse + locationImageId, ownCourse + logoImageId, ownVenue + courseImageId,
                ownVenue + locationImageId, ownVenue + logoImageId, ownCourse + UUID.randomUUID(), ownVenue + UUID.randomUUID())) {
            MvcResult res = send(p1.owner().token(), "DELETE", url, null);
            if (res.getResponse().getStatus() != 404) {
                problems.add("owner1 -> DELETE " + url + ": expected 404 but got " + res.getResponse().getStatus());
            }
        }
        for (String url : List.of(ownCourse + "order", ownVenue + "order")) {
            MvcResult res = send(p1.owner().token(), "PUT", url, "{\"imageIds\":[\"" + courseImageId + "\",\"" + locationImageId + "\"]}");
            if (res.getResponse().getStatus() != 400 || res.getResponse().getContentAsString().contains(courseImageId)) {
                problems.add("owner1 -> PUT " + url + ": expected 400 INVALID_IMAGE_ORDER, got " + res.getResponse().getStatus());
            }
        }
        assertThat(problems).isEmpty();
        assertThat(imageSnapshot()).isEqualTo(before);
    }

    @Test
    void staffMayChangeEveryPictureOfTheProviderItsVenuesAndCourses() throws Exception {
        ensureImages();
        List<String> problems = new ArrayList<>();
        // The three course routes are open to STAFF: upload, order, delete.
        MvcResult added = sendImage(staff1.token(), imageRoutes().get(2), "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/photos");
        assertThat(added.getResponse().getStatus()).as(added.getResponse().getContentAsString()).isEqualTo(201);
        String id = read(added.getResponse().getContentAsString(), "$.id");
        assertThat(send(staff1.token(), "PUT", "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/photos/order", "{\"imageIds\":[\"" + id + "\"]}")
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(send(staff1.token(), "DELETE", "/api/v1/providers/" + p1.id() + "/courses/" + p1.courseId() + "/photos/" + id, null)
                .getResponse().getStatus()).isEqualTo(204);
        assertThat(problems).isEmpty();
    }

    @Test
    void noTokenIs401OnEveryPictureRouteAndTheAdminRemovalIsAdminOnly() throws Exception {
        ensureImages();
        String before = imageSnapshot();
        List<String> problems = new ArrayList<>();
        for (ImgRoute r : imageRoutes()) {
            expectImage(problems, "anonymous", r, imgFill(r.path(), p2.id(), p2, courseImageId), null, 401, "UNAUTHENTICATED");
        }
        String url = "/api/v1/admin/images/" + courseImageId;
        assertThat(send(null, "DELETE", url, "{}").getResponse().getStatus()).isEqualTo(401);
        for (Login who : List.of(userA, userB, p1.owner(), p2.owner(), staff1)) {
            MvcResult res = send(who.token(), "DELETE", url, "{}");
            if (res.getResponse().getStatus() != 403) {
                problems.add(who.email() + " -> DELETE " + url + ": expected 403 but got " + res.getResponse().getStatus());
            }
        }
        assertThat(problems).isEmpty();
        assertThat(imageSnapshot()).isEqualTo(before);
    }

    /**
     * Admin panel step (doc 23 sections 6 and 7): the admin routes that take an id are refused for everyone but an admin, also for the
     * owner of the very id (B on B's account, owner2 on P2); nothing changes. An admin's location edit looks the location up together
     * with the provider of the path: P1's id with P2's location is 404 and P2 is untouched.
     */
    @Test
    void theAdminPanelRoutesWithIdsAreAdminOnlyAndALocationIsLookedUpWithItsProvider() throws Exception {
        String accountBefore = accountSnapshot(userB);
        String p1Before = providerSnapshot(p1);
        String p2Before = providerSnapshot(p2);
        String application = p2.applicationId() != null ? p2.applicationId() : UUID.randomUUID().toString();
        String edit = "{\"note\":\"x\",\"version\":0,\"changes\":{\"name\":\"Hacked\"}}";
        // Sponsor promotions (doc 28) belong to nobody: the admin routes are admin only, whoever the caller is.
        String promotion = UUID.randomUUID().toString();
        jdbc.update("insert into promotion (id, sponsor_name, title_tr, title_en, status, starts_at, ends_at) values (?::uuid, 'Idor Sponsor', 'Idor TR', 'Idor EN', 'ACTIVE', now() - interval '1 day', now() + interval '1 day')", promotion);
        String promotionPut = "{\"sponsorName\":\"Hacked\",\"titleTr\":\"Hacked\",\"titleEn\":\"Hacked\",\"startsAt\":\"2030-01-01T10:00:00Z\",\"endsAt\":\"2030-01-02T10:00:00Z\",\"version\":0}";
        List<String[]> routes = List.of(
                new String[] {"GET", "/api/v1/admin/applications/" + application, null},
                new String[] {"PATCH", "/api/v1/admin/accounts/" + userB.accountId(), "{\"note\":\"x\",\"changes\":{\"firstName\":\"Hacked\"}}"},
                new String[] {"PATCH", "/api/v1/admin/providers/" + p2.id(), edit},
                new String[] {"PATCH", "/api/v1/admin/providers/" + p2.id() + "/locations/" + p2.locationId(),
                        "{\"note\":\"x\",\"version\":0,\"changes\":{\"label\":\"Hacked\"}}"},
                new String[] {"PATCH", "/api/v1/admin/courses/" + p2.courseId(), edit},
                new String[] {"POST", "/api/v1/admin/providers/" + p2.id() + "/membership/plan", "{\"plan\":\"PRO\",\"note\":\"x\"}"},
                new String[] {"DELETE", "/api/v1/admin/accounts/" + userB.accountId(), "{}"},
                new String[] {"DELETE", "/api/v1/admin/providers/" + p2.id(), "{}"},
                new String[] {"DELETE", "/api/v1/admin/courses/" + p2.courseId(), "{}"},
                new String[] {"GET", "/api/v1/admin/promotions/" + promotion, null},
                new String[] {"PUT", "/api/v1/admin/promotions/" + promotion, promotionPut},
                new String[] {"POST", "/api/v1/admin/promotions/" + promotion + "/end", null},
                new String[] {"DELETE", "/api/v1/admin/promotions/" + promotion, null});
        List<String> problems = new ArrayList<>();
        for (String[] r : routes) {
            int anonymous = send(null, r[0], r[1], r[2]).getResponse().getStatus();
            if (anonymous != 401) {
                problems.add("anonymous -> " + r[0] + " " + r[1] + ": expected 401 but got " + anonymous);
            }
            for (Login who : List.of(userA, userB, p1.owner(), p2.owner(), staff1)) {
                int status = send(who.token(), r[0], r[1], r[2]).getResponse().getStatus();
                if (status != 403) {
                    problems.add(who.email() + " -> " + r[0] + " " + r[1] + ": expected 403 but got " + status);
                }
            }
        }
        int crossed = send(admin.token(), "PATCH", "/api/v1/admin/providers/" + p1.id() + "/locations/" + p2.locationId(),
                "{\"note\":\"x\",\"version\":0,\"changes\":{\"label\":\"Hacked\"}}").getResponse().getStatus();
        if (crossed != 404) {
            problems.add("admin -> PATCH P1's id with P2's location: expected 404 but got " + crossed);
        }
        assertThat(problems).isEmpty();
        assertThat(accountSnapshot(userB)).isEqualTo(accountBefore);
        assertThat(providerSnapshot(p1)).isEqualTo(p1Before);
        assertThat(providerSnapshot(p2)).isEqualTo(p2Before);
        assertThat(jdbc.queryForObject("select sponsor_name || status || version from promotion where id = ?::uuid", String.class, promotion)).isEqualTo("Idor SponsorACTIVE0");
        jdbc.update("delete from promotion where id = ?::uuid", promotion);
    }
}
