package com.kursbul.api.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The provider's lists (doc 16, 19, 21): the fixed {@code sort} whitelist on the course, application and conversation lists with a
 * Turkish-correct name order, 400 for an unknown value, and the shared state of the whole provider: an application is "seen" once
 * (the first time any manager opens it) and a conversation read by one manager is read for all of them.
 */
class ProviderListSortAndSeenTest extends ApplicationTestBase {

    private static final String[] NAMES = {"Zeynep", "Çiğdem", "Ahmet", "Işık"};
    private static final List<String> NAME_ASC = List.of("Ahmet", "Çiğdem", "Işık", "Zeynep");

    private String json(Login who, String url, int status) throws Exception {
        MvcResult r = mvc.perform(authed(get(url), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    private List<String> values(String json, String path) {
        return JsonPath.read(json, path);
    }

    private void assertInvalidSort(Login who, String url) throws Exception {
        assertThat(read(json(who, url + (url.contains("?") ? "&" : "?") + "sort=NOPE", 400), "$.code")).isEqualTo("INVALID_REQUEST");
        // The old names of the fields are not accepted as sort values either.
        json(who, url + (url.contains("?") ? "&" : "?") + "sort=name", 400);
    }

    // ---------------------------------------------------------------- courses

    @Test
    void theCourseListSortsByTheWhitelistWithTurkishNames() throws Exception {
        Org org = org();
        for (String n : NAMES) {
            course(org, "ART", b -> b.put("name", n + " Kursu"));
        }
        String url = "/api/v1/providers/" + org.providerId() + "/courses";
        List<String> asc = NAME_ASC.stream().map(n -> n + " Kursu").toList();
        assertThat(values(json(org.staff(), url + "?sort=NAME_ASC", 200), "$.items[*].name")).isEqualTo(asc);
        assertThat(values(json(org.staff(), url + "?sort=NAME_DESC", 200), "$.items[*].name")).isEqualTo(asc.reversed());
        List<String> created = List.of(NAMES).stream().map(n -> n + " Kursu").toList();
        assertThat(values(json(org.staff(), url + "?sort=OLDEST", 200), "$.items[*].name")).isEqualTo(created);
        assertThat(values(json(org.staff(), url + "?sort=NEWEST", 200), "$.items[*].name")).isEqualTo(created.reversed());
        // No sort: newest first, as before.
        assertThat(values(json(org.staff(), url, 200), "$.items[*].name")).isEqualTo(created.reversed());
        assertInvalidSort(org.staff(), url);
        // The name search folds Turkish letters, takes % literally and works together with the sort and the status.
        String first = asc.get(0);
        String needle = com.kursbul.api.util.Text.fold(first).split(" ")[0];
        assertThat(values(json(org.staff(), url + "?q=" + needle, 200), "$.items[*].name")).contains(first);
        assertThat(values(json(org.staff(), url + "?q=KURSU&sort=NAME_ASC", 200), "$.items[*].name")).isEqualTo(asc);
        assertThat(values(json(org.staff(), url + "?q=%25", 200), "$.items[*].name")).isEmpty();
        assertThat(values(json(org.staff(), url + "?q=kursu&status=ARCHIVED", 200), "$.items[*].name")).isEmpty();
    }

    // ---------------------------------------------------------------- applications

    @Test
    void theApplicationListSortsByTheWhitelistAndMarksNewOnesUnseen() throws Exception {
        Org org = org();
        String courseId = course(org, "ART", null);
        Map<String, String> ids = new LinkedHashMap<>();
        for (String n : NAMES) {
            ids.put(n, applicationId(submit(plainUser(), childBody(courseId, n, "Deneme"))));
        }
        String url = "/api/v1/providers/" + org.providerId() + "/applications";
        assertThat(values(json(org.owner(), url + "?sort=NAME_ASC", 200), "$.items[*].applicantFirstName")).isEqualTo(NAME_ASC);
        assertThat(values(json(org.owner(), url + "?sort=NAME_DESC", 200), "$.items[*].applicantFirstName")).isEqualTo(NAME_ASC.reversed());
        assertThat(values(json(org.owner(), url + "?sort=OLDEST", 200), "$.items[*].applicantFirstName")).isEqualTo(List.of(NAMES));
        assertThat(values(json(org.owner(), url + "?sort=NEWEST", 200), "$.items[*].applicantFirstName")).isEqualTo(List.of(NAMES).reversed());
        // The course-level list takes the same values.
        assertThat(values(json(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/applications?sort=NAME_ASC", 200),
                "$.items[*].applicantFirstName")).isEqualTo(NAME_ASC);
        // q: a part of the first and last name together, Turkish letters folded; a wildcard is plain text.
        assertThat(values(json(org.owner(), url + "?q=isik", 200), "$.items[*].applicantFirstName")).containsExactly("Işık");
        assertThat(values(json(org.owner(), url + "?q=met den&sort=NAME_ASC", 200), "$.items[*].applicantFirstName")).containsExactly("Ahmet");
        assertThat(values(json(org.owner(), url + "?q=%25", 200), "$.items[*].applicantFirstName")).isEmpty();
        assertThat(values(json(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/applications?q=zey", 200),
                "$.items[*].applicantFirstName")).containsExactly("Zeynep");
        // STATUS: SUBMITTED comes before IN_REVIEW.
        act(org.owner(), org, ids.get("Ahmet"), "review");
        List<String> byStatus = values(json(org.owner(), url + "?sort=STATUS", 200), "$.items[*].status");
        assertThat(byStatus).containsExactly("SUBMITTED", "SUBMITTED", "SUBMITTED", "IN_REVIEW");
        assertInvalidSort(org.owner(), url);
        assertInvalidSort(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + courseId + "/applications");
    }

    @Test
    void anApplicationIsSeenOnceByTheFirstManagerWhoOpensIt() throws Exception {
        Org org = org();
        String courseId = course(org, "ART", null);
        String app = applicationId(submit(plainUser(), childBody(courseId, "Ahmet", "Deneme")));
        String url = "/api/v1/providers/" + org.providerId() + "/applications";

        // Listing does not mark it; the row is "new" for every manager.
        for (Login manager : List.of(org.owner(), org.staff())) {
            String list = json(manager, url, 200);
            assertThat(values(list, "$.items[*].unseen")).isNotEmpty();
            assertThat(read(list, "$.items[0].unseen")).isEqualTo("true");
            assertThat(read(list, "$.items[0].providerSeenAt")).isEqualTo("null");
        }
        assertThat(jdbc.queryForObject("select provider_seen_at from application where id = ?::uuid", java.sql.Timestamp.class, app)).isNull();
        assertThat(values(json(org.owner(), url + "?unseen=true", 200), "$.items[*].id")).containsExactly(app);

        // The staff member opens it first: seen for the whole provider.
        json(org.staff(), url + "/" + app, 200);
        java.sql.Timestamp first = jdbc.queryForObject("select provider_seen_at from application where id = ?::uuid", java.sql.Timestamp.class, app);
        assertThat(first).isNotNull();
        assertThat(read(json(org.owner(), url, 200), "$.items[0].unseen")).isEqualTo("false");
        assertThat(values(json(org.owner(), url + "?unseen=true", 200), "$.items[*].id")).isEmpty();
        assertThat(values(json(org.owner(), url + "?unseen=false", 200), "$.items[*].id")).containsExactly(app);

        // A second manager opening it and a status action keep the first time.
        json(org.owner(), url + "/" + app, 200);
        act(org.owner(), org, app, "review");
        assertThat(jdbc.queryForObject("select provider_seen_at from application where id = ?::uuid", java.sql.Timestamp.class, app)).isEqualTo(first);
    }

    // ---------------------------------------------------------------- conversations

    private String startThread(Login user, Org org, String text) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("providerId", org.providerId());
        m.put("body", text);
        MvcResult r = postAs(user, "/api/v1/accounts/" + user.accountId() + "/conversations", toJson(m));
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return read(r.getResponse().getContentAsString(), "$.id");
    }

    @Test
    void theConversationListSortsByTheWhitelistWithTurkishNames() throws Exception {
        Org org = org();
        for (String n : NAMES) {
            Login u = plainUser();
            jdbc.update("update account set first_name = ?, last_name = 'Deneme' where id = ?::uuid", n, u.accountId());
            startThread(u, org, "Merhaba " + n);
        }
        String url = "/api/v1/providers/" + org.providerId() + "/conversations";
        assertThat(values(json(org.owner(), url + "?sort=NAME_ASC", 200), "$.items[*].userFirstName")).isEqualTo(NAME_ASC);
        assertThat(values(json(org.owner(), url + "?sort=NAME_DESC", 200), "$.items[*].userFirstName")).isEqualTo(NAME_ASC.reversed());
        assertThat(values(json(org.owner(), url + "?sort=OLDEST", 200), "$.items[*].userFirstName")).isEqualTo(List.of(NAMES));
        assertThat(values(json(org.owner(), url + "?sort=NEWEST", 200), "$.items[*].userFirstName")).isEqualTo(List.of(NAMES).reversed());
        assertThat(values(json(org.owner(), url, 200), "$.items[*].userFirstName")).isEqualTo(List.of(NAMES).reversed());
        assertInvalidSort(org.owner(), url);
    }

    @Test
    void aConversationOpenedByOneManagerIsReadForTheOther() throws Exception {
        Org org = org();
        Login user = plainUser();
        String id = startThread(user, org, "Merhaba");
        String url = "/api/v1/providers/" + org.providerId() + "/conversations";
        assertThat(read(json(org.owner(), url, 200), "$.items[0].unreadCount")).isEqualTo("1");
        assertThat(read(json(org.staff(), url, 200), "$.items[0].unreadCount")).isEqualTo("1");

        assertThat(postAs(org.owner(), url + "/" + id + "/read", "").getResponse().getStatus()).isEqualTo(200);
        assertThat(read(json(org.staff(), url, 200), "$.items[0].unreadCount")).isEqualTo("0");
        assertThat(read(json(org.owner(), url, 200), "$.items[0].unreadCount")).isEqualTo("0");

        // A new message from the user is unread for both again.
        MvcResult sent = postAs(user, "/api/v1/accounts/" + user.accountId() + "/conversations/" + id + "/messages", toJson(Map.of("body", "Tekrar")));
        assertThat(sent.getResponse().getStatus()).isEqualTo(201);
        assertThat(read(json(org.staff(), url, 200), "$.items[0].unreadCount")).isEqualTo("1");
        assertThat(read(json(org.owner(), url, 200), "$.items[0].unreadCount")).isEqualTo("1");
        // Nobody is tracked as the reader: the per-manager read rows are gone.
        assertThat(jdbc.queryForObject("select count(*) from conversation_read_state where conversation_id = ?::uuid and account_id <> ?::uuid", Integer.class, id, user.accountId()))
                .isZero();
    }
}
