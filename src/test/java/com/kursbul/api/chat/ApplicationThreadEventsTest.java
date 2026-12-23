package com.kursbul.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Application steps as quiet lines in the thread (doc 21, "Application steps in the thread"): the line of a new application finds or
 * creates the thread without the start limit, every later status adds a line with the right side and snapshot, the lines are not
 * unread and write no NEW_MESSAGE notice, a step line cannot be reported, and the application answers carry the thread id.
 * The start limit is 1 a day here, so a thread made by an application that was counted would show.
 */
@TestPropertySource(properties = {"kursbul.rate-limit.chat-starts-per-account-per-day=1"})
class ApplicationThreadEventsTest extends ApplicationTestBase {

    private MvcResult call(String method, Login who, String url, String body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        b.header("Authorization", "Bearer " + who.token());
        return mvc.perform(b).andReturn();
    }

    private String ok(String method, Login who, String url, String body, int status) throws Exception {
        MvcResult r = call(method, who, url, body);
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " " + r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private static String uBase(Login u) {
        return "/api/v1/accounts/" + u.accountId() + "/conversations";
    }

    private static String pBase(Org o) {
        return "/api/v1/providers/" + o.providerId() + "/conversations";
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private String apply(Login u, String courseId) throws Exception {
        return applicationId(submit(u, childBody(courseId, "Kid", "Tester")));
    }

    private String applySports(Login u, String courseId) throws Exception {
        return applicationId(submit(u, sportsChildBody(courseId, "Kid", "Tester", false, null)));
    }

    private String threadOf(Login u) throws Exception {
        return read(ok("GET", u, uBase(u), null, 200), "$.items[0].id");
    }

    private String userMessages(Login u, String threadId) throws Exception {
        return ok("GET", u, uBase(u) + "/" + threadId + "/messages", null, 200);
    }

    private String providerMessages(Org o, String threadId) throws Exception {
        return ok("GET", o.owner(), pBase(o) + "/" + threadId + "/messages", null, 200);
    }

    private static List<Object> values(String json, String path) {
        return JsonPath.read(json, path);
    }

    private int notices(Login who) {
        return count("select count(*) from notification where account_id = ?::uuid and type = 'NEW_MESSAGE'", who.accountId());
    }

    @Test
    void aNewApplicationMakesTheThreadWithAQuietLineAndNoStartIsCounted() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String appId = apply(u, courseId);

        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u.accountId())).isEqualTo(1);
        String list = ok("GET", u, uBase(u), null, 200);
        assertThat(read(list, "$.totalElements")).isEqualTo("1");
        assertThat(read(list, "$.items[0].startedBy")).isEqualTo("USER");
        assertThat(read(list, "$.items[0].courseId")).isEqualTo(courseId);
        assertThat(read(list, "$.items[0].unreadCount")).isEqualTo("0");
        assertThat(read(list, "$.items[0].lastMessage")).isEqualTo("null");
        assertThat(read(list, "$.items[0].lastEvent.status")).isEqualTo("SUBMITTED");
        assertThat(read(list, "$.items[0].lastMessageAt")).isNotEqualTo("null");
        String threadId = read(list, "$.items[0].id");

        // The line, as the user sees it and as the provider sees it.
        String mine = userMessages(u, threadId);
        assertThat(read(mine, "$.items.length()")).isEqualTo("1");
        assertThat(read(mine, "$.items[0].kind")).isEqualTo("APPLICATION_EVENT");
        assertThat(read(mine, "$.items[0].body")).isEqualTo("null");
        assertThat(read(mine, "$.items[0].senderName")).isEqualTo("null");
        assertThat(read(mine, "$.items[0].side")).isEqualTo("USER");
        assertThat(read(mine, "$.items[0].own")).isEqualTo("true");
        assertThat(read(mine, "$.items[0].event.applicationId")).isEqualTo(appId);
        assertThat(read(mine, "$.items[0].event.status")).isEqualTo("SUBMITTED");
        assertThat(read(mine, "$.items[0].event.courseId")).isEqualTo(courseId);
        assertThat(read(mine, "$.items[0].event.courseName")).startsWith("Kurs ");
        assertThat(read(mine, "$.items[0].event.tryoutAt")).isEqualTo("null");
        assertThat(read(providerMessages(o, threadId), "$.items[0].own")).isEqualTo("false");
        assertThat(read(providerMessages(o, threadId), "$.items[0].senderName")).isEqualTo("null");

        // Quiet: nobody has anything unread, no NEW_MESSAGE notice for anybody, the provider's number is 0 too.
        String theirs = ok("GET", o.owner(), pBase(o), null, 200);
        assertThat(read(theirs, "$.items[0].unreadCount")).isEqualTo("0");
        assertThat(read(theirs, "$.items[0].lastEvent.courseName")).startsWith("Kurs ");
        assertThat(notices(u)).isZero();
        assertThat(notices(o.owner())).isZero();
        assertThat(notices(o.staff())).isZero();

        // The thread id is on the application answers of both sides (detail and list).
        assertThat(read(applicantGet(u, appId), "$.conversationId")).isEqualTo(threadId);
        assertThat(read(ok("GET", u, accountBase(u).replaceAll("/$", ""), null, 200), "$.items[0].conversationId")).isEqualTo(threadId);
        assertThat(read(ok("GET", o.owner(), providerBase(o) + appId, null, 200), "$.conversationId")).isEqualTo(threadId);
        assertThat(read(ok("GET", o.owner(), providerBase(o).replaceAll("/$", ""), null, 200), "$.items[0].conversationId")).isEqualTo(threadId);

        // Not counted in the start limit (1 a day here): the user can still start a thread with another provider, and then the limit bites.
        Org other = org();
        Org third = org();
        ok("POST", u, uBase(u), toJson(Map.of("providerId", other.providerId(), "body", "hello")), 201);
        ok("POST", u, uBase(u), toJson(Map.of("providerId", third.providerId(), "body", "hello")), 429);
        // Another application to the same provider reuses the thread.
        String second = course(o, "ART", null);
        apply(u, second);
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid and provider_id = ?::uuid", u.accountId(), o.providerId()))
                .isEqualTo(1);
        assertThat(read(ok("GET", u, uBase(u) + "/" + threadId, null, 200), "$.courseId")).isEqualTo(second);
    }

    @Test
    void anApplicationReusesAnExistingThreadAndKeepsItsLastTextMessage() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String threadId = read(ok("POST", u, uBase(u), toJson(Map.of("providerId", o.providerId(), "body", "Before I apply")), 201), "$.id");
        apply(u, courseId);
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u.accountId())).isEqualTo(1);
        String thread = ok("GET", u, uBase(u) + "/" + threadId, null, 200);
        assertThat(read(thread, "$.lastMessage.preview")).isEqualTo("Before I apply");
        assertThat(read(thread, "$.lastEvent.status")).isEqualTo("SUBMITTED");
        assertThat(read(thread, "$.courseId")).isEqualTo(courseId);
        assertThat(values(userMessages(u, threadId), "$.items[*].kind")).containsExactly("TEXT", "APPLICATION_EVENT");
        // The provider's one unread message is still the user's text only.
        assertThat(read(ok("GET", o.owner(), pBase(o) + "/" + threadId, null, 200), "$.unreadCount")).isEqualTo("1");
        // A text message after the line: lastEvent is gone (the newest item is text again).
        ok("POST", o.owner(), pBase(o) + "/" + threadId + "/messages", toJson(Map.of("body", "Welcome")), 201);
        thread = ok("GET", u, uBase(u) + "/" + threadId, null, 200);
        assertThat(read(thread, "$.lastEvent")).isEqualTo("null");
        assertThat(read(thread, "$.lastMessage.preview")).isEqualTo("Welcome");
        assertThat(read(thread, "$.unreadCount")).isEqualTo("1");
    }

    @Test
    void everyStatusChangeAddsALineWithTheRightSideAndTheLinesAreNotUnread() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);

        // Provider path: review, accept, remove.
        Login u = plainUser();
        String app = apply(u, courseId);
        String threadId = threadOf(u);
        act(o.owner(), o, app, "review");
        act(o.owner(), o, app, "accept");
        act(o.staff(), o, app, "remove");
        String lines = userMessages(u, threadId);
        assertThat(values(lines, "$.items[*].event.status")).containsExactly("SUBMITTED", "IN_REVIEW", "ACCEPTED", "REMOVED");
        assertThat(values(lines, "$.items[*].side")).containsExactly("USER", "PROVIDER", "PROVIDER", "PROVIDER");
        assertThat(values(lines, "$.items[*].own")).containsExactly(true, false, false, false);
        assertThat(values(providerMessages(o, threadId), "$.items[*].own")).containsExactly(false, true, true, true);
        assertThat(read(ok("GET", u, uBase(u) + "/" + threadId, null, 200), "$.lastEvent.status")).isEqualTo("REMOVED");
        assertThat(read(ok("GET", u, uBase(u) + "/" + threadId, null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(read(ok("GET", o.owner(), pBase(o) + "/" + threadId, null, 200), "$.unreadCount")).isEqualTo("0");

        // Reject, and the user's own steps: withdraw and leave.
        Login v = plainUser();
        String rejected = apply(v, courseId);
        act(o.owner(), o, rejected, "reject", "{\"version\":" + versionOf(o.owner(), o, rejected) + ",\"reason\":\"COURSE_FULL\"}");
        assertThat(values(userMessages(v, threadOf(v)), "$.items[*].event.status")).containsExactly("SUBMITTED", "REJECTED");

        Login w = plainUser();
        String withdrawn = apply(w, courseId);
        assertThat(applicantPost(w, withdrawn, "withdraw").getResponse().getStatus()).isEqualTo(200);
        String wl = userMessages(w, threadOf(w));
        assertThat(values(wl, "$.items[*].event.status")).containsExactly("SUBMITTED", "WITHDRAWN");
        assertThat(values(wl, "$.items[*].side")).containsExactly("USER", "USER");

        Login x = plainUser();
        String left = apply(x, courseId);
        act(o.owner(), o, left, "accept");
        assertThat(applicantPost(x, left, "leave").getResponse().getStatus()).isEqualTo(200);
        String xl = userMessages(x, threadOf(x));
        assertThat(values(xl, "$.items[*].event.status")).containsExactly("SUBMITTED", "ACCEPTED", "LEFT");
        assertThat(values(xl, "$.items[*].side")).containsExactly("USER", "PROVIDER", "USER");
        assertThat(values(xl, "$.items[*].own")).containsExactly(true, false, true);

        // Still quiet after all that.
        for (Login who : List.of(u, v, w, x)) {
            assertThat(notices(who)).isZero();
        }
        assertThat(notices(o.owner())).isZero();
    }

    @Test
    void aTryoutLineHasTimeAndPlaceButNeverTheNotes() throws Exception {
        Org o = org();
        String courseId = course(o, "SPORTS", b -> b.put("tryoutRequired", true));
        Login u = plainUser();
        String app = applySports(u, courseId);
        String threadId = threadOf(u);
        MvcResult invited = act(o.owner(), o, app, "tryout-invitation", tryoutBody(versionOf(o.owner(), o, app), "Kadikoy Spor Salonu"));
        assertThat(invited.getResponse().getStatus()).isEqualTo(200);

        for (String json : List.of(userMessages(u, threadId), providerMessages(o, threadId))) {
            assertThat(read(json, "$.items[1].event.status")).isEqualTo("TRYOUT_PENDING");
            assertThat(read(json, "$.items[1].event.tryoutPlace")).isEqualTo("Kadikoy Spor Salonu");
            assertThat(read(json, "$.items[1].event.tryoutAt")).isNotEqualTo("null");
            assertThat(read(json, "$.items[0].event.tryoutPlace")).as("only the tryout line has the place").isEqualTo("null");
            assertThat(json).doesNotContain("Bring sports shoes");
        }
        assertThat(count("select count(*) from message where conversation_id = ?::uuid and tryout_place = 'Kadikoy Spor Salonu'", threadId)).isEqualTo(1);
        // The next line does not repeat the tryout.
        act(o.owner(), o, app, "accept");
        assertThat(read(userMessages(u, threadId), "$.items[2].event.tryoutAt")).isEqualTo("null");
    }

    @Test
    void aBlockedThreadStillGetsLinesButStaysClosedForText() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String app = apply(u, courseId);
        String threadId = threadOf(u);
        ok("POST", u, uBase(u) + "/" + threadId + "/block", null, 200);
        act(o.owner(), o, app, "review");
        assertThat(values(userMessages(u, threadId), "$.items[*].event.status")).containsExactly("SUBMITTED", "IN_REVIEW");
        assertThat(read(ok("GET", u, uBase(u) + "/" + threadId, null, 200), "$.canSend")).isEqualTo("false");
        assertThat(read(ok("POST", o.owner(), pBase(o) + "/" + threadId + "/messages", toJson(Map.of("body", "hi")), 409), "$.code"))
                .isEqualTo("CONVERSATION_BLOCKED");
    }

    @Test
    void pollingReturnsLinesAndAStepLineCannotBeReported() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String app = apply(u, courseId);
        String threadId = threadOf(u);
        String first = read(userMessages(u, threadId), "$.items[0].id");
        act(o.owner(), o, app, "review");
        String polled = ok("GET", u, uBase(u) + "/" + threadId + "/messages?after=" + first, null, 200);
        assertThat(values(polled, "$.items[*].event.status")).containsExactly("IN_REVIEW");

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("targetType", "MESSAGE");
        report.put("targetId", first);
        report.put("reason", "not allowed");
        assertThat(read(ok("POST", u, "/api/v1/accounts/" + u.accountId() + "/reports", toJson(report), 404), "$.code")).isEqualTo("MESSAGE_NOT_FOUND");
        report.put("targetId", read(polled, "$.items[0].id"));
        assertThat(read(ok("POST", o.owner(), "/api/v1/accounts/" + o.owner().accountId() + "/reports", toJson(report), 404), "$.code"))
                .isEqualTo("MESSAGE_NOT_FOUND");
    }

    @Test
    void deletingTheAccountStillDeletesThreadAndLines() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String app = apply(u, courseId);
        String threadId = threadOf(u);
        act(o.owner(), o, app, "review");
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", threadId)).isEqualTo(2);
        ok("DELETE", u, "/api/v1/accounts/" + u.accountId(), "{\"password\":\"" + PASSWORD + "\"}", 204);
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", threadId)).isZero();
        assertThat(count("select count(*) from conversation where id = ?::uuid", threadId)).isZero();
    }

    @Test
    void theApplicationDetailListsEveryStepNewestFirstForBothSides() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String app = apply(u, courseId);
        act(o.owner(), o, app, "review");
        act(o.owner(), o, app, "accept");

        String mine = ok("GET", u, accountBase(u) + app, null, 200);
        assertThat(values(mine, "$.history[*].status")).containsExactly("ACCEPTED", "IN_REVIEW", "SUBMITTED");
        assertThat(values(mine, "$.history[*].at")).doesNotContainNull();
        String theirs = ok("GET", o.owner(), providerBase(o) + app, null, 200);
        assertThat(values(theirs, "$.history[*].status")).containsExactly("ACCEPTED", "IN_REVIEW", "SUBMITTED");
    }

    @Test
    void withoutItsLinesTheHistoryFallsBackToTheApplicationDates() throws Exception {
        Org o = org();
        String courseId = course(o, "ART", null);
        Login u = plainUser();
        String app = apply(u, courseId);
        act(o.owner(), o, app, "review");
        act(o.owner(), o, app, "accept");
        assertThat(applicantPost(u, app, "leave").getResponse().getStatus()).isEqualTo(200);
        // As after retention removed the quiet thread (or for an application older than V35): no lines at all.
        jdbc.update("delete from message where application_id = ?::uuid", app);

        String mine = ok("GET", u, accountBase(u) + app, null, 200);
        assertThat(values(mine, "$.history[*].status")).as("IN_REVIEW keeps no date of its own").containsExactly("LEFT", "ACCEPTED", "SUBMITTED");
    }
}
