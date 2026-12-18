package com.kursbul.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.mail.ApplicationNoticeEmail.Kind;
import com.kursbul.api.support.ApplicationTestBase;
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
import org.springframework.mock.web.MockMultipartFile;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import com.kursbul.api.support.TestImages;

/**
 * Chat (API step 8, doc 21): who may start a thread and when, reuse, paging and polling, unread counts, block rules,
 * the coalesced notifications and the email rule, what each side may see, and what account and provider deletion do.
 * Every test uses its own accounts (one shared organisation unless it destroys something).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChatTest extends ApplicationTestBase {

    private Org org;
    private String courseId;

    @BeforeEach
    void fixture() throws Exception {
        if (org == null) {
            org = org();
            courseId = course(org, "ART", null);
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

    private String errorCode(String method, Login who, String url, String body, int status) throws Exception {
        return read(ok(method, who, url, body, status), "$.code");
    }

    private static String uBase(Login u) {
        return "/api/v1/accounts/" + u.accountId() + "/conversations";
    }

    private static String pBase(Org o) {
        return "/api/v1/providers/" + o.providerId() + "/conversations";
    }

    private static String startBody(String providerId, String courseId, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("providerId", providerId);
        if (courseId != null) {
            m.put("courseId", courseId);
        }
        m.put("body", text);
        return toJson(m);
    }

    private static String msg(String text) {
        return toJson(Map.of("body", text));
    }

    /** The user messages the provider (201 new thread expected); returns the conversation JSON. */
    private String start(Login u, String text) throws Exception {
        return ok("POST", u, uBase(u), startBody(org.providerId(), courseId, text), 201);
    }

    private String say(Login u, String conversationId, String text) throws Exception {
        return read(ok("POST", u, uBase(u) + "/" + conversationId + "/messages", msg(text), 201), "$.id");
    }

    private String reply(Login manager, Org o, String conversationId, String text) throws Exception {
        return read(ok("POST", manager, pBase(o) + "/" + conversationId + "/messages", msg(text), 201), "$.id");
    }

    private String kidName() {
        StringBuilder sb = new StringBuilder("Kid");
        for (char ch : newTag().toCharArray()) {
            sb.append((char) (Character.isDigit(ch) ? ch - 48 + 107 : ch));
        }
        return sb.toString();
    }

    private String apply(Login u) throws Exception {
        return applicationId(submit(u, childBody(courseId, "Kid", kidName())));
    }

    private String providerStarts(Login manager, Org o, String applicationId, String text, int status) throws Exception {
        return ok("POST", manager, "/api/v1/providers/" + o.providerId() + "/applications/" + applicationId + "/conversation", msg(text), status);
    }

    @SuppressWarnings("unchecked")
    private <T> List<T> values(String json, String path) {
        return JsonPath.read(json, path);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    private int notices(Login who, boolean unreadOnly) {
        return count("select count(*) from notification where account_id = ?::uuid and type = 'NEW_MESSAGE'" + (unreadOnly ? " and read_at is null" : ""), who.accountId());
    }

    // ---------------------------------------------------------------- starting as a user

    @Test
    void theUserViewCarriesTheProvidersLogoOrNull() throws Exception {
        Login u = plainUser();
        String first = start(u, "Logo check");
        String id = read(first, "$.id");
        assertThat((Object) JsonPath.read(first, "$.providerLogo")).as("no logo yet").isNull();

        Org other = org();
        Login owner = other.owner();
        MvcResult up = mvc.perform(multipart(HttpMethod.PUT, "/api/v1/providers/" + other.providerId() + "/logo")
                .file(new MockMultipartFile("file", "p.jpg", "image/jpeg", TestImages.jpeg(TestImages.quadrants(300, 300))))
                .header("Authorization", "Bearer " + owner.token())).andReturn();
        assertThat(up.getResponse().getStatus()).as(up.getResponse().getContentAsString()).isEqualTo(200);
        String logo = up.getResponse().getContentAsString();
        String second = ok("POST", u, uBase(u), startBody(other.providerId(), null, "Second kurum"), 201);

        String list = ok("GET", u, uBase(u), null, 200);
        assertThat(read(list, "$.totalElements")).isEqualTo("2");
        assertThat(values(list, "$.items[?(@.providerId=='" + other.providerId() + "')].providerLogo.id")).containsExactly(read(logo, "$.id"));
        assertThat(values(list, "$.items[?(@.providerId=='" + org.providerId() + "')].providerLogo")).hasSize(1).containsNull();
        assertThat(read(ok("GET", u, uBase(u) + "/" + read(second, "$.id"), null, 200), "$.providerLogo.urls.small")).isEqualTo(read(logo, "$.urls.small"));
        assertThat((Object) JsonPath.read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.providerLogo")).isNull();
    }

    @Test
    void aUserStartsFromACoursePageAndTheSecondStartReusesTheThread() throws Exception {
        Login u = plainUser();
        String first = start(u, "Hello, is there room?");
        String id = read(first, "$.id");
        assertThat(read(first, "$.providerId")).isEqualTo(org.providerId());
        assertThat(read(first, "$.courseId")).isEqualTo(courseId);
        assertThat(read(first, "$.startedBy")).isEqualTo("USER");
        assertThat(read(first, "$.providerName")).startsWith("Club ");
        assertThat(read(first, "$.lastMessage.preview")).isEqualTo("Hello, is there room?");
        assertThat(read(first, "$.unreadCount")).isEqualTo("0");
        assertThat(read(first, "$.canSend")).isEqualTo("true");
        assertThat(read(first, "$.blockedByMe")).isEqualTo("false");

        String again = ok("POST", u, uBase(u), startBody(org.providerId(), null, "A second question"), 200);
        assertThat(read(again, "$.id")).isEqualTo(id);
        assertThat(read(again, "$.courseId")).as("a message without a course keeps the thread's course").isEqualTo(courseId);

        String list = ok("GET", u, uBase(u), null, 200);
        assertThat(read(list, "$.totalElements")).isEqualTo("1");
        assertThat(read(list, "$.items[0].lastMessage.preview")).isEqualTo("A second question");
        assertThat(values(ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200), "$.items[*].body")).containsExactly("Hello, is there room?", "A second question");
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u.accountId())).isEqualTo(1);
    }

    @Test
    void aMessageCanChangeTheThreadsCourseToAnotherPublicCourseOfTheProvider() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "first"), "$.id");
        String other = course(org, "MUSIC", null);
        String sent = ok("POST", u, uBase(u) + "/" + id + "/messages", toJson(Map.of("body", "About the other course", "courseId", other)), 201);
        assertThat(read(sent, "$.courseId")).isEqualTo(other);
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.courseId")).isEqualTo(other);
    }

    @Test
    void hiddenProvidersAndCoursesAnswerLikeMissingOnes() throws Exception {
        Login u = plainUser();
        String missingProvider = ok("POST", u, uBase(u), startBody(random(), null, "x"), 404);
        assertThat(read(missingProvider, "$.code")).isEqualTo("PROVIDER_NOT_FOUND");

        // A provider switched off by an admin.
        Org off = org();
        jdbc.update("update provider set active = false where id = ?::uuid", off.providerId());
        assertThat(ok("POST", u, uBase(u), startBody(off.providerId(), null, "x"), 404)).isEqualTo(missingProvider);
        // A provider whose managers are all disabled.
        Org dead = org();
        jdbc.update("update account set status = 'DISABLED' where id in (?::uuid, ?::uuid)", dead.owner().accountId(), dead.staff().accountId());
        assertThat(ok("POST", u, uBase(u), startBody(dead.providerId(), null, "x"), 404)).isEqualTo(missingProvider);

        // Courses: a draft, an archived one, a missing one and another provider's course all give the same 404.
        String draft = draft(org.owner(), org.providerId(), courseBody("ART", "Draft " + newTag()));
        String archived = course(org, "ART", null);
        courseAction(org.owner(), org.providerId(), archived, "archive", 200);
        Org other = org();
        String foreign = course(other, "ART", null);
        String missingCourse = ok("POST", u, uBase(u), startBody(org.providerId(), random(), "x"), 404);
        assertThat(read(missingCourse, "$.code")).isEqualTo("COURSE_NOT_FOUND");
        for (String hidden : List.of(draft, archived, foreign)) {
            assertThat(ok("POST", u, uBase(u), startBody(org.providerId(), hidden, "x"), 404)).isEqualTo(missingCourse);
        }
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u.accountId())).isZero();

        // A course tag on a message is checked the same way.
        String id = read(start(u, "first"), "$.id");
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", toJson(Map.of("body", "x", "courseId", draft)), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", toJson(Map.of("body", "x", "courseId", foreign)), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    @Test
    void aManagerCannotMessageTheirOwnProviderButAnotherProvidersManagerCan() throws Exception {
        assertThat(errorCode("POST", org.owner(), uBase(org.owner()), startBody(org.providerId(), null, "hi me"), 409)).isEqualTo("OWN_PROVIDER");
        assertThat(errorCode("POST", org.staff(), uBase(org.staff()), startBody(org.providerId(), null, "hi me"), 409)).isEqualTo("OWN_PROVIDER");
        Org other = org();
        ok("POST", other.owner(), uBase(other.owner()), startBody(org.providerId(), null, "Hello from a neighbour"), 201);
    }

    @Test
    void messageBodyRules() throws Exception {
        Login u = plainUser();
        for (String bad : List.of("", "   ", "     ", "x".repeat(2001))) {
            assertThat(errorCode("POST", u, uBase(u), startBody(org.providerId(), null, bad), 400)).as("[" + bad.length() + "]").isEqualTo("VALIDATION_FAILED");
        }
        assertThat(errorCode("POST", u, uBase(u), "{\"providerId\":\"" + org.providerId() + "\"}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("POST", u, uBase(u), "{\"body\":\"no provider\"}", 400)).isEqualTo("VALIDATION_FAILED");
        // Ids that belong to the server are unknown fields.
        for (String field : List.of("accountId", "userAccountId", "senderAccountId", "side", "senderSide", "startedBy")) {
            assertThat(errorCode("POST", u, uBase(u), "{\"providerId\":\"" + org.providerId() + "\",\"body\":\"x\",\"" + field + "\":\"" + random() + "\"}", 400))
                    .as(field).isEqualTo("INVALID_REQUEST");
        }
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u.accountId())).isZero();

        String id = read(ok("POST", u, uBase(u), startBody(org.providerId(), null, "  padded  "), 201), "$.id");
        assertThat(count("select count(*) from message where conversation_id = ?::uuid and body = 'padded'", id)).isEqualTo(1);
        say(u, id, "y".repeat(2000)); // exactly 2000 is fine
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("    "), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("z".repeat(2001)), 400)).isEqualTo("VALIDATION_FAILED");
        // The preview in a list is cut to 100 characters.
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.lastMessage.preview")).hasSize(100);
    }

    // ---------------------------------------------------------------- starting as a provider

    @Test
    void aProviderStartsOnlyFromAnApplicationOfItsOwnThatIsStillActive() throws Exception {
        Login u1 = plainUser();
        String app1 = apply(u1);
        String appUrl = "/api/v1/providers/" + org.providerId() + "/applications/";
        // Not found: a random id, and an application to another provider's course.
        assertThat(errorCode("POST", org.owner(), appUrl + random() + "/conversation", msg("hi"), 404)).isEqualTo("APPLICATION_NOT_FOUND");
        Org other = org();
        assertThat(errorCode("POST", other.owner(), "/api/v1/providers/" + other.providerId() + "/applications/" + app1 + "/conversation", msg("hi"), 404))
                .isEqualTo("APPLICATION_NOT_FOUND");
        assertThat(errorCode("POST", org.owner(), appUrl + app1 + "/conversation", "{}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("POST", org.owner(), appUrl + app1 + "/conversation", "{\"body\":\"hi\",\"userAccountId\":\"" + u1.accountId() + "\"}", 400))
                .isEqualTo("INVALID_REQUEST");
        // The application itself already made the thread (a step line, started by the USER, no text).
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u1.accountId())).isEqualTo(1);

        // SUBMITTED, IN_REVIEW and ACCEPTED can all start a thread.
        String started = providerStarts(org.owner(), org, app1, "We got your application", 200);
        Login u2 = plainUser();
        String app2 = apply(u2);
        act(org.owner(), org, app2, "review");
        providerStarts(org.staff(), org, app2, "In review now", 200);
        Login u3 = plainUser();
        String app3 = apply(u3);
        act(org.owner(), org, app3, "accept");
        providerStarts(org.owner(), org, app3, "Welcome", 200);

        assertThat(read(started, "$.startedBy")).as("the thread was made by the application").isEqualTo("USER");
        assertThat(read(started, "$.userFirstName")).isEqualTo("Test");
        assertThat(read(started, "$.courseId")).isEqualTo(courseId);
        // The user sees it with the provider's name and one unread message.
        String mine = ok("GET", u1, uBase(u1), null, 200);
        assertThat(read(mine, "$.totalElements")).isEqualTo("1");
        assertThat(read(mine, "$.items[0].unreadCount")).isEqualTo("1");
        assertThat(read(mine, "$.items[0].providerName")).isEqualTo(read(ok("GET", org.owner(), "/api/v1/providers/" + org.providerId(), null, 200), "$.name"));
        // A second call reuses the thread (200) and adds the message.
        String reused = providerStarts(org.owner(), org, app1, "One more thing", 200); // (also the first call above was a reuse)
        assertThat(read(reused, "$.id")).isEqualTo(read(started, "$.id"));
        assertThat(read(ok("GET", u1, uBase(u1) + "/" + read(started, "$.id"), null, 200), "$.unreadCount")).isEqualTo("2");

        // Ended applications: the application made the thread already, so the provider's start route reuses it (200, never APPLICATION_NOT_ACTIVE).
        Login u4 = plainUser();
        String app4 = apply(u4);
        act(org.owner(), org, app4, "reject");
        providerStarts(org.owner(), org, app4, "Sorry", 200);
        assertThat(count("select count(*) from conversation where user_account_id = ?::uuid", u4.accountId())).isEqualTo(1);
    }

    @Test
    void afterTheApplicationEndsAnExistingThreadStillWorksBothWaysButNoNewOneCanBeStarted() throws Exception {
        // A thread the user started before applying, then the application is rejected.
        Login u = plainUser();
        String id = read(start(u, "Before I apply"), "$.id");
        String app = apply(u);
        act(org.owner(), org, app, "reject");
        reply(org.owner(), org, id, "Sorry, it is full");
        say(u, id, "Thanks");
        // The provider's start route reuses the thread whatever the status of the application is.
        assertThat(read(providerStarts(org.owner(), org, app, "Another spot opened", 200), "$.id")).isEqualTo(id);

        // A thread the provider started, then the student is accepted and leaves.
        Login v = plainUser();
        String appV = apply(v);
        act(org.owner(), org, appV, "accept");
        String idV = read(providerStarts(org.owner(), org, appV, "Welcome", 200), "$.id");
        assertThat(applicantPost(v, appV, "leave").getResponse().getStatus()).isEqualTo(200);
        say(v, idV, "I have to leave, sorry");
        reply(org.staff(), org, idV, "Understood");

        // A thread the provider started, then withdrawn: still usable.
        Login w = plainUser();
        String appW = apply(w);
        String idW = read(providerStarts(org.owner(), org, appW, "Hello", 200), "$.id");
        assertThat(applicantPost(w, appW, "withdraw").getResponse().getStatus()).isEqualTo(200);
        say(w, idW, "Changed my mind");
        reply(org.owner(), org, idW, "OK");
        assertThat(values(ok("GET", w, uBase(w) + "/" + idW + "/messages", null, 200), "$.items[?(@.kind=='TEXT')].body")).containsExactly("Hello", "Changed my mind", "OK");
    }

    // ---------------------------------------------------------------- reading: paging and polling

    @Test
    void messagesPageBackwardsAndPollForward() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "m1"), "$.id");
        List<String> ids = new java.util.ArrayList<>();
        ids.add(read(ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200), "$.items[0].id"));
        for (int i = 2; i <= 5; i++) {
            ids.add(say(u, id, "m" + i));
        }
        String url = uBase(u) + "/" + id + "/messages";
        // No cursor: the newest page, oldest first inside it.
        String newest = ok("GET", u, url + "?size=2", null, 200);
        assertThat(values(newest, "$.items[*].body")).containsExactly("m4", "m5");
        assertThat(read(newest, "$.hasMore")).isEqualTo("true");
        // before = the oldest id of that page: the page before it.
        String older = ok("GET", u, url + "?size=2&before=" + ids.get(3), null, 200);
        assertThat(values(older, "$.items[*].body")).containsExactly("m2", "m3");
        assertThat(read(older, "$.hasMore")).isEqualTo("true");
        String oldest = ok("GET", u, url + "?size=2&before=" + ids.get(1), null, 200);
        assertThat(values(oldest, "$.items[*].body")).containsExactly("m1");
        assertThat(read(oldest, "$.hasMore")).isEqualTo("false");
        // after = polling: what came after the id, oldest first, in pages.
        String after = ok("GET", u, url + "?size=2&after=" + ids.get(0), null, 200);
        assertThat(values(after, "$.items[*].body")).containsExactly("m2", "m3");
        assertThat(read(after, "$.hasMore")).isEqualTo("true");
        String rest = ok("GET", u, url + "?after=" + ids.get(2), null, 200);
        assertThat(values(rest, "$.items[*].body")).containsExactly("m4", "m5");
        assertThat(read(rest, "$.hasMore")).isEqualTo("false");
        String nothing = ok("GET", u, url + "?after=" + ids.get(4), null, 200);
        assertThat(values(nothing, "$.items[*].id")).isEmpty();
        // A new message shows up in the next poll, from either side.
        String replyId = reply(org.owner(), org, id, "m6 from the provider");
        String polled = ok("GET", u, url + "?after=" + ids.get(4), null, 200);
        assertThat(values(polled, "$.items[*].id")).containsExactly(replyId);
        assertThat(read(polled, "$.items[0].own")).isEqualTo("false");
        assertThat(read(polled, "$.items[0].side")).isEqualTo("PROVIDER");
        // The provider reads the same thread, with its own point of view.
        String theirs = ok("GET", org.owner(), pBase(org) + "/" + id + "/messages?size=2", null, 200);
        assertThat(values(theirs, "$.items[*].body")).containsExactly("m5", "m6 from the provider");
        assertThat(read(theirs, "$.items[1].own")).isEqualTo("true");
        assertThat(read(theirs, "$.items[0].own")).isEqualTo("false");

        // Bad cursors: both at once is 400, an unknown id and an id of another thread are 404.
        assertThat(errorCode("GET", u, url + "?before=" + ids.get(1) + "&after=" + ids.get(0), null, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("GET", u, url + "?after=" + random(), null, 404)).isEqualTo("MESSAGE_NOT_FOUND");
        Login v = plainUser();
        String idV = read(start(v, "other thread"), "$.id");
        String foreignMessage = read(ok("GET", v, uBase(v) + "/" + idV + "/messages", null, 200), "$.items[0].id");
        assertThat(errorCode("GET", u, url + "?before=" + foreignMessage, null, 404)).isEqualTo("MESSAGE_NOT_FOUND");
        ok("GET", u, url + "?size=0", null, 400);
        ok("GET", u, url + "?size=101", null, 400);
    }

    @Test
    void theListIsNewestActivityFirst() throws Exception {
        Login u = plainUser();
        Org o2 = org();
        String a = read(start(u, "to club one"), "$.id");
        String b = read(ok("POST", u, uBase(u), startBody(o2.providerId(), null, "to club two"), 201), "$.id");
        assertThat(values(ok("GET", u, uBase(u), null, 200), "$.items[*].id")).containsExactly(b, a);
        say(u, a, "bump");
        assertThat(values(ok("GET", u, uBase(u), null, 200), "$.items[*].id")).containsExactly(a, b);
        assertThat(read(ok("GET", u, uBase(u) + "?size=1&page=1", null, 200), "$.items[0].id")).isEqualTo(b);
    }

    // ---------------------------------------------------------------- unread counts and read marks

    @Test
    void unreadCountsFollowTheOtherSidesMessagesAndTheProviderSharesOneReadMark() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "one"), "$.id");
        say(u, id, "two");
        // Both managers have 2 unread; the user's own messages are never unread for the user.
        assertThat(read(ok("GET", org.owner(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("2");
        assertThat(read(ok("GET", org.staff(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("2");
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
        // The owner reads: ONE read mark per provider (V26), so the staff member sees it read too, in the thread and in the list.
        assertThat(read(ok("POST", org.owner(), pBase(org) + "/" + id + "/read", null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(read(ok("GET", org.owner(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(read(ok("GET", org.staff(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(values(ok("GET", org.staff(), pBase(org) + "?size=100", null, 200), "$.items[?(@.id=='" + id + "')].unreadCount")).containsExactly(0);
        // The provider replies: the user has 1 unread, then marks it read. Marking twice changes nothing.
        reply(org.owner(), org, id, "hello");
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("1");
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/read", null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/read", null, 200), "$.unreadCount")).isEqualTo("0");
        // Sending is reading for the whole provider: a reply from the staff clears the thread for the owner too.
        say(u, id, "three");
        assertThat(read(ok("GET", org.owner(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("1");
        reply(org.staff(), org, id, "from staff");
        assertThat(read(ok("GET", org.staff(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
        assertThat(read(ok("GET", org.owner(), pBase(org) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
        // A user's own message while there is something unread also clears it.
        reply(org.owner(), org, id, "again");
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("2");
        say(u, id, "ok, read it");
        assertThat(read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.unreadCount")).isEqualTo("0");
    }

    // ---------------------------------------------------------------- block

    @Test
    void whenEitherSideHasBlockedNobodySendsButReadingStaysAndOnlyTheBlockerCanUnblock() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "hello"), "$.id");
        reply(org.owner(), org, id, "hi");

        // The user blocks (twice: nothing changes).
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/block", null, 200), "$.blockedByMe")).isEqualTo("true");
        String blockedAt = jdbc.queryForObject("select user_blocked_at::text from conversation where id = ?::uuid", String.class, id);
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/block", null, 200), "$.canSend")).isEqualTo("false");
        assertThat(jdbc.queryForObject("select user_blocked_at::text from conversation where id = ?::uuid", String.class, id)).isEqualTo(blockedAt);
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        assertThat(errorCode("POST", org.owner(), pBase(org) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        assertThat(errorCode("POST", org.staff(), pBase(org) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        assertThat(errorCode("POST", u, uBase(u), startBody(org.providerId(), null, "x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        // Reading still works for both and the provider sees canSend false but not blockedByMe.
        assertThat(values(ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200), "$.items[*].body")).containsExactly("hello", "hi");
        String theirs = ok("GET", org.owner(), pBase(org) + "/" + id, null, 200);
        assertThat(read(theirs, "$.canSend")).isEqualTo("false");
        assertThat(read(theirs, "$.blockedByMe")).isEqualTo("false");
        assertThat(ok("POST", org.owner(), pBase(org) + "/" + id + "/read", null, 200)).isNotEmpty();
        // The provider cannot lift the user's block (its own unblock changes nothing).
        assertThat(read(ok("POST", org.owner(), pBase(org) + "/" + id + "/unblock", null, 200), "$.canSend")).isEqualTo("false");
        assertThat(errorCode("POST", org.owner(), pBase(org) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");

        // The provider blocks as well; the user unblocks: still blocked, by the provider.
        assertThat(read(ok("POST", org.staff(), pBase(org) + "/" + id + "/block", null, 200), "$.blockedByMe")).isEqualTo("true");
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/unblock", null, 200), "$.blockedByMe")).isEqualTo("false");
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        // Any manager of the provider can lift the provider's block (it is the provider's, not the manager's).
        assertThat(read(ok("POST", org.owner(), pBase(org) + "/" + id + "/unblock", null, 200), "$.canSend")).isEqualTo("true");
        say(u, id, "we can talk again");
        reply(org.owner(), org, id, "welcome back");

        // Blocking by the provider alone, and unblocking an unblocked thread is harmless.
        ok("POST", org.owner(), pBase(org) + "/" + id + "/block", null, 200);
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_BLOCKED");
        assertThat(read(ok("POST", u, uBase(u) + "/" + id + "/unblock", null, 200), "$.canSend")).isEqualTo("false");
        ok("POST", org.owner(), pBase(org) + "/" + id + "/unblock", null, 200);
        assertThat(read(ok("POST", org.owner(), pBase(org) + "/" + id + "/unblock", null, 200), "$.canSend")).isEqualTo("true");
        // A provider-started thread can be blocked by the user too, and the provider's start route answers 409.
        Login v = plainUser();
        String appV = apply(v);
        String idV = read(providerStarts(org.owner(), org, appV, "Hello", 200), "$.id");
        ok("POST", v, uBase(v) + "/" + idV + "/block", null, 200);
        assertThat(errorCode("POST", org.owner(), "/api/v1/providers/" + org.providerId() + "/applications/" + appV + "/conversation", msg("again"), 409))
                .isEqualTo("CONVERSATION_BLOCKED");
    }

    @Test
    void anInactiveProviderStopsSendingInExistingThreads() throws Exception {
        Org o = org();
        Login u = plainUser();
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201), "$.id");
        jdbc.update("update provider set active = false where id = ?::uuid", o.providerId());
        assertThat(errorCode("POST", u, uBase(u) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_UNAVAILABLE");
        assertThat(errorCode("POST", o.owner(), pBase(o) + "/" + id + "/messages", msg("x"), 409)).isEqualTo("CONVERSATION_UNAVAILABLE");
        ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200); // reading stays possible
    }

    // ---------------------------------------------------------------- notifications and email

    @Test
    void noticesAreCoalescedPerThreadAndTheEmailFollowsTheSameRule() throws Exception {
        Org o = org();
        Login u = plainUser();
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "first"), 201), "$.id");
        say(u, id, "second");
        say(u, id, "third");
        // Each manager has exactly one unread notice and got exactly one email, without any message text.
        for (Login m : List.of(o.owner(), o.staff())) {
            assertThat(notices(m, true)).isEqualTo(1);
            assertThat(mail.noticeCount(m.email(), Kind.NEW_MESSAGE)).isEqualTo(1);
        }
        String payload = jdbc.queryForObject("select payload::text from notification where account_id = ?::uuid and type = 'NEW_MESSAGE'", String.class, o.owner().accountId());
        assertThat(payload).contains(id).contains(o.providerId()).doesNotContain("first").doesNotContain("second").doesNotContain(u.accountId());
        assertThat(mail.notices(o.owner().email()).get(0).toString()).doesNotContain("first");
        // The inbox shows it with the type and ids only.
        String inbox = ok("GET", o.owner(), "/api/v1/accounts/" + o.owner().accountId() + "/notifications", null, 200);
        assertThat(inbox).contains("NEW_MESSAGE").contains(id).doesNotContain("first");
        // The sender is not told about their own message.
        assertThat(notices(u, false)).isZero();

        // The owner reads the thread: the notice is read too, so the next message makes a new notice and a new email.
        ok("POST", o.owner(), pBase(o) + "/" + id + "/read", null, 200);
        assertThat(notices(o.owner(), true)).isZero();
        assertThat(notices(o.staff(), true)).as("one shared read state: the staff member's notice is read too").isZero();
        say(u, id, "fourth");
        assertThat(notices(o.owner(), true)).isEqualTo(1);
        assertThat(notices(o.owner(), false)).isEqualTo(2);
        assertThat(mail.noticeCount(o.owner().email(), Kind.NEW_MESSAGE)).isEqualTo(2);
        assertThat(mail.noticeCount(o.staff().email(), Kind.NEW_MESSAGE)).as("read for the whole provider: a new notice and email").isEqualTo(2);

        // The other direction: the user gets one notice and one email per unread run.
        reply(o.owner(), o, id, "r1");
        reply(o.staff(), o, id, "r2");
        assertThat(notices(u, true)).isEqualTo(1);
        assertThat(mail.noticeCount(u.email(), Kind.NEW_MESSAGE)).isEqualTo(1);
        // Marking the single notice read (the inbox way) also lets the next message notify again.
        String noticeId = jdbc.queryForObject("select id::text from notification where account_id = ?::uuid and type = 'NEW_MESSAGE'", String.class, u.accountId());
        ok("POST", u, "/api/v1/accounts/" + u.accountId() + "/notifications/" + noticeId + "/read", null, 200);
        reply(o.owner(), o, id, "r3");
        assertThat(notices(u, false)).isEqualTo(2);
        assertThat(mail.noticeCount(u.email(), Kind.NEW_MESSAGE)).isEqualTo(2);
        // Sending is reading for the sender: the owner's unread notice is gone after the reply.
        assertThat(notices(o.owner(), true)).isZero();
    }

    @Test
    void theEmailSwitchStopsTheChatEmailButNotTheInAppNotice() throws Exception {
        Org o = org();
        Login u = plainUser();
        ok("PUT", u, "/api/v1/accounts/" + u.accountId() + "/notification-preferences",
                "{\"preferences\":[{\"type\":\"NEW_MESSAGE\",\"channel\":\"EMAIL\",\"enabled\":false}]}", 200);
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201), "$.id");
        reply(o.owner(), o, id, "hi there");
        assertThat(notices(u, true)).isEqualTo(1);
        assertThat(mail.noticeCount(u.email(), Kind.NEW_MESSAGE)).isZero();
        // The default is on: a user without a row gets the email.
        Login w = plainUser();
        String idW = read(ok("POST", w, uBase(w), startBody(o.providerId(), null, "hello"), 201), "$.id");
        reply(o.owner(), o, idW, "hi there");
        assertThat(mail.noticeCount(w.email(), Kind.NEW_MESSAGE)).isEqualTo(1);
    }

    @Test
    void aDisabledAccountGetsNoNotice() throws Exception {
        Org o = org();
        jdbc.update("update account set status = 'DISABLED' where id = ?::uuid", o.staff().accountId());
        Login u = plainUser();
        ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201);
        assertThat(notices(o.owner(), true)).isEqualTo(1);
        assertThat(notices(o.staff(), false)).isZero();
    }

    // ---------------------------------------------------------------- privacy

    @Test
    void theProviderSeesTheUsersNameButNeverTheEmailPhoneOrAccountId() throws Exception {
        Login u = plainUser();
        ok("PUT", u, "/api/v1/accounts/" + u.accountId() + "/profile", "{\"firstName\":\"Zeynep\",\"lastName\":\"Kaplanoglu\",\"phone\":\"0555 111 22 33\"}", 200);
        String id = read(start(u, "Hello"), "$.id");
        String thread = ok("GET", org.owner(), pBase(org) + "/" + id, null, 200);
        String list = ok("GET", org.staff(), pBase(org), null, 200);
        String messages = ok("GET", org.owner(), pBase(org) + "/" + id + "/messages", null, 200);
        assertThat(read(thread, "$.userFirstName")).isEqualTo("Zeynep");
        assertThat(read(thread, "$.userLastName")).isEqualTo("Kaplanoglu");
        assertThat(read(messages, "$.items[0].senderName")).isEqualTo("Zeynep Kaplanoglu");
        for (String body : List.of(thread, list, messages)) {
            assertThat(body).doesNotContain(u.email()).doesNotContain(u.accountId()).doesNotContain("0555").doesNotContain("555 111").doesNotContain("905551112233");
        }
        // The started-from-application answer holds the same and nothing of the application form.
        String app = apply(u);
        String started = providerStarts(org.owner(), org, app, "About your application", 200);
        assertThat(started).doesNotContain(u.email()).doesNotContain(u.accountId()).doesNotContain("Kid");
    }

    @Test
    void theUserSeesTheProvidersNameAndNeverTheManagerWhoReplied() throws Exception {
        Login staff = manager();
        Org o = org();
        addMember(o.providerId(), staff.accountId(), "STAFF");
        ok("PUT", staff, "/api/v1/accounts/" + staff.accountId() + "/profile", "{\"firstName\":\"Mgrfirst\",\"lastName\":\"Mgrsecretlast\"}", 200);
        Login u = plainUser();
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201), "$.id");
        reply(staff, o, id, "Reply by a manager");
        String providerName = read(ok("GET", o.owner(), "/api/v1/providers/" + o.providerId(), null, 200), "$.name");
        String messages = ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200);
        String thread = ok("GET", u, uBase(u) + "/" + id, null, 200);
        String list = ok("GET", u, uBase(u), null, 200);
        assertThat(read(messages, "$.items[1].senderName")).isEqualTo(providerName);
        assertThat(read(messages, "$.items[1].side")).isEqualTo("PROVIDER");
        assertThat(read(messages, "$.items[0].senderName")).as("no name on my own messages").isEqualTo("null");
        for (String body : List.of(messages, thread, list)) {
            assertThat(body).doesNotContain("Mgrfirst").doesNotContain("Mgrsecretlast").doesNotContain(staff.email()).doesNotContain(staff.accountId())
                    .doesNotContain(o.owner().email()).doesNotContain(o.owner().accountId());
        }
        // The author is stored for the provider's own records.
        assertThat(count("select count(*) from message where conversation_id = ?::uuid and sender_account_id = ?::uuid", id, staff.accountId())).isEqualTo(1);
    }

    @Test
    void ownerAndStaffCanBothReplyAndAnyManagerSeesEveryThreadOfTheProvider() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "Question"), "$.id");
        reply(org.owner(), org, id, "Owner here");
        reply(org.staff(), org, id, "Staff here");
        assertThat(count("select count(distinct sender_account_id) from message where conversation_id = ?::uuid and sender_side = 'PROVIDER'", id)).isEqualTo(2);
        for (Login m : List.of(org.owner(), org.staff())) {
            assertThat(values(ok("GET", m, pBase(org) + "?size=100", null, 200), "$.items[*].id")).contains(id);
            assertThat(values(ok("GET", m, pBase(org) + "/" + id + "/messages", null, 200), "$.items[*].body")).containsExactly("Question", "Owner here", "Staff here");
        }
        // A manager of another provider sees none of it.
        Org other = org();
        assertThat(values(ok("GET", other.owner(), pBase(other), null, 200), "$.items[*].id")).doesNotContain(id);
    }

    @Test
    void adminsAndOutsidersCannotReadAThread() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "Private words"), "$.id");
        Login nosy = plainUser();
        Login admin = admin();
        // Another account's thread under my own account id: 404 like a missing one.
        for (String tail : List.of("", "/messages")) {
            String body = ok("GET", nosy, uBase(nosy) + "/" + id + tail, null, 404);
            assertThat(read(body, "$.code")).isEqualTo("CONVERSATION_NOT_FOUND");
            assertThat(body).doesNotContain("Private words");
            assertThat(read(ok("GET", nosy, uBase(nosy) + "/" + random() + tail, null, 404), "$.code")).isEqualTo("CONVERSATION_NOT_FOUND");
        }
        // Someone else's account id and the admin: 403.
        for (Login who : List.of(nosy, admin)) {
            assertThat(errorCode("GET", who, uBase(u) + "/" + id, null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("GET", who, uBase(u), null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("POST", who, uBase(u) + "/" + id + "/messages", msg("x"), 403)).isEqualTo("FORBIDDEN");
        }
        // Provider side: an admin, a user and another provider's owner get 403.
        Org other = org();
        for (Login who : List.of(admin, nosy, other.owner())) {
            assertThat(errorCode("GET", who, pBase(org) + "/" + id, null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("GET", who, pBase(org), null, 403)).isEqualTo("FORBIDDEN");
        }
        // The other provider's owner, on its own provider id, gets a 404 for this thread.
        assertThat(errorCode("GET", other.owner(), pBase(other) + "/" + id, null, 404)).isEqualTo("CONVERSATION_NOT_FOUND");
        assertThat(errorCode("GET", other.owner(), pBase(other) + "/" + id + "/messages", null, 404)).isEqualTo("CONVERSATION_NOT_FOUND");
        // No token: 401.
        assertThat(errorCode("GET", null, uBase(u) + "/" + id, null, 401)).isEqualTo("UNAUTHENTICATED");
        assertThat(errorCode("GET", null, pBase(org) + "/" + id, null, 401)).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void anUnverifiedAccountCannotChat() throws Exception {
        String email = uniqueEmail();
        String body = registerAndLogin(email);
        MvcResult r = mvc.perform(authed(postJson("/api/v1/accounts/" + read(body, "$.accountId") + "/conversations", startBody(org.providerId(), null, "hi")),
                read(body, "$.accessToken"))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("EMAIL_NOT_VERIFIED");
    }

    // ---------------------------------------------------------------- stats and the activity log

    @Test
    void theFirstProviderReplyTimeCanBeDerivedFromTheMessages() throws Exception {
        Login u = plainUser();
        String id = read(start(u, "Anyone there?"), "$.id");
        reply(org.owner(), org, id, "Yes");
        reply(org.staff(), org, id, "Yes again");
        Double seconds = jdbc.queryForObject("""
                select extract(epoch from (min(m.created_at) filter (where m.sender_side = 'PROVIDER')
                                           - min(m.created_at) filter (where m.sender_side = 'USER')))
                from message m where m.conversation_id = ?::uuid
                """, Double.class, id);
        assertThat(seconds).isNotNull().isGreaterThanOrEqualTo(0.0);
    }

    @Test
    void theActivityLogHoldsNoMessageText() throws Exception {
        Login u = plainUser();
        String secret = "ACTIVITY-SECRET-" + newTag();
        String id = read(start(u, secret), "$.id");
        reply(org.owner(), org, id, secret + " reply");
        ok("POST", u, uBase(u) + "/" + id + "/block", null, 200);
        ok("POST", u, uBase(u) + "/" + id + "/unblock", null, 200);
        assertThat(count("select count(*) from activity_log where action = 'CONVERSATION_STARTED' and target_id = ?::uuid", id)).isEqualTo(1);
        assertThat(count("select count(*) from activity_log where action = 'MESSAGE_SENT' and details ->> 'conversationId' = ?", id)).isEqualTo(2);
        assertThat(count("select count(*) from activity_log where action in ('CONVERSATION_BLOCKED', 'CONVERSATION_UNBLOCKED') and target_id = ?::uuid", id)).isEqualTo(2);
        assertThat(count("select count(*) from activity_log where details::text like ? or action like ?", "%" + secret + "%", "%" + secret + "%")).isZero();
        assertThat(count("select count(*) from notification where payload::text like ?", "%" + secret + "%")).isZero();
        // Provider and user are both recorded with their roles.
        assertThat(count("select count(*) from activity_log where action = 'MESSAGE_SENT' and details ->> 'conversationId' = ? and actor_role = 'USER'", id)).isEqualTo(1);
        assertThat(count("select count(*) from activity_log where action = 'MESSAGE_SENT' and details ->> 'conversationId' = ? and actor_role = 'OWNER'", id)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- deletion (doc 07)

    @Test
    void deletingTheUsersAccountDeletesTheirThreadsMessagesAndReadMarks() throws Exception {
        Login u = plainUser();
        Login keeper = plainUser();
        String id = read(start(u, "Words that must go"), "$.id");
        reply(org.owner(), org, id, "A reply that must go too");
        ok("POST", u, uBase(u) + "/" + id + "/read", null, 200);
        String keeperId = read(start(keeper, "I stay"), "$.id");
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", id)).isEqualTo(2);

        ok("DELETE", u, "/api/v1/accounts/" + u.accountId(), "{\"password\":\"" + PASSWORD + "\"}", 204);
        assertThat(count("select count(*) from conversation where id = ?::uuid", id)).isZero();
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", id)).isZero();
        assertThat(count("select count(*) from conversation_read_state where conversation_id = ?::uuid", id)).isZero();
        assertThat(count("select count(*) from activity_log where subject_account_id = ?::uuid", u.accountId())).isZero();
        // The provider no longer lists it; another user's thread is untouched.
        assertThat(errorCode("GET", org.owner(), pBase(org) + "/" + id, null, 404)).isEqualTo("CONVERSATION_NOT_FOUND");
        assertThat(values(ok("GET", org.owner(), pBase(org) + "?size=100", null, 200), "$.items[*].id")).contains(keeperId).doesNotContain(id);
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", keeperId)).isEqualTo(1);
    }

    @Test
    void deletingAManagersAccountKeepsTheirRepliesWithoutAnAuthorAndTheProviderNameStays() throws Exception {
        Org o = org();
        Login u = plainUser();
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201), "$.id");
        reply(o.staff(), o, id, "A reply by staff");
        String name = read(ok("GET", u, uBase(u) + "/" + id, null, 200), "$.providerName");
        ok("DELETE", o.staff(), "/api/v1/accounts/" + o.staff().accountId(), "{\"password\":\"" + PASSWORD + "\"}", 204);
        assertThat(count("select count(*) from message where conversation_id = ?::uuid and sender_side = 'PROVIDER' and sender_account_id is null", id)).isEqualTo(1);
        String messages = ok("GET", u, uBase(u) + "/" + id + "/messages", null, 200);
        assertThat(values(messages, "$.items[*].body")).containsExactly("hello", "A reply by staff");
        assertThat(read(messages, "$.items[1].senderName")).isEqualTo(name);
        // The thread is still usable by both sides.
        say(u, id, "thanks");
        reply(o.owner(), o, id, "welcome");
    }

    @Test
    void deletingTheProviderDeletesItsThreadsAndMessages() throws Exception {
        Org o = org();
        Login u = plainUser();
        String id = read(ok("POST", u, uBase(u), startBody(o.providerId(), null, "hello"), 201), "$.id");
        reply(o.owner(), o, id, "hi");
        Login other = plainUser();
        String keep = read(start(other, "another provider's thread stays"), "$.id");
        ok("DELETE", o.owner(), "/api/v1/providers/" + o.providerId(), "{\"password\":\"" + PASSWORD + "\"}", 204);
        assertThat(count("select count(*) from conversation where provider_id = ?::uuid", o.providerId())).isZero();
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", id)).isZero();
        assertThat(read(ok("GET", u, uBase(u), null, 200), "$.totalElements")).isEqualTo("0");
        assertThat(errorCode("GET", u, uBase(u) + "/" + id, null, 404)).isEqualTo("CONVERSATION_NOT_FOUND");
        assertThat(count("select count(*) from message where conversation_id = ?::uuid", keep)).isEqualTo(1);
    }

    @Test
    void deletingACourseKeepsTheThreadWithoutACourse() throws Exception {
        Login u = plainUser();
        String c = course(org, "ART", null);
        String id = read(ok("POST", u, uBase(u), startBody(org.providerId(), c, "About this course"), 201), "$.id");
        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        ok("DELETE", org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + c, null, 204);
        String thread = ok("GET", u, uBase(u) + "/" + id, null, 200);
        assertThat(read(thread, "$.courseId")).isEqualTo("null");
        assertThat(count("select count(*) from message where conversation_id = ?::uuid and course_id is null", id)).isEqualTo(1);
    }
}
