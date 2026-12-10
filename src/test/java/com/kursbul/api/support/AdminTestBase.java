package com.kursbul.api.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers for the admin tests (API step 9b): calls with any token, threads, reports, the admin log. All names are invented. */
public abstract class AdminTestBase extends ApplicationTestBase {

    protected MvcResult call(String method, Login who, String url, String body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        if (who != null) {
            b.header("Authorization", "Bearer " + who.token());
        }
        return mvc.perform(b).andReturn();
    }

    protected String ok(String method, Login who, String url, String body, int status) throws Exception {
        MvcResult r = call(method, who, url, body);
        assertThat(r.getResponse().getStatus()).as(method + " " + url + " " + r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    protected String errorCode(String method, Login who, String url, String body, int status) throws Exception {
        return read(ok(method, who, url, body, status), "$.code");
    }

    protected Org orgOf(Login owner, Login staff, String providerId) {
        return new Org(owner, staff, providerId);
    }

    protected int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    protected void rename(Login who, String first, String last) {
        jdbc.update("update account set first_name = ?, last_name = ? where id = ?::uuid", first, last, who.accountId());
    }

    protected static String uBase(Login u) {
        return "/api/v1/accounts/" + u.accountId();
    }

    protected static String report(String type, String targetId, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("targetType", type);
        m.put("targetId", targetId);
        m.put("reason", reason);
        return toJson(m);
    }

    /** A user reports something (201); returns the report id. */
    protected String reportBy(Login u, String type, String targetId, String reason) throws Exception {
        return read(ok("POST", u, uBase(u) + "/reports", report(type, targetId, reason), 201), "$.id");
    }

    /** The user starts a thread with the organisation (201); returns the conversation id and the first message id. */
    protected String[] startThread(Login u, Org o, String text) throws Exception {
        String body = toJson(Map.of("providerId", o.providerId(), "body", text));
        // 201 for a new thread; 200 when the (provider, user) thread already exists (an application creates it, with its step lines).
        MvcResult started = call("POST", u, uBase(u) + "/conversations", body);
        assertThat(started.getResponse().getStatus()).as(started.getResponse().getContentAsString()).isIn(200, 201);
        String id = read(started.getResponse().getContentAsString(), "$.id");
        // The written message, not a step line (those have no body).
        String first = read(ok("GET", u, uBase(u) + "/conversations/" + id + "/messages", null, 200), "$.items[?(@.body=='" + text + "')].id")
                .replaceAll("[\\[\\]\"]", "");
        return new String[] {id, first};
    }

    protected String userSays(Login u, String conversationId, String text) throws Exception {
        return read(ok("POST", u, uBase(u) + "/conversations/" + conversationId + "/messages", toJson(Map.of("body", text)), 201), "$.id");
    }

    protected String providerSays(Login manager, Org o, String conversationId, String text) throws Exception {
        return read(ok("POST", manager, "/api/v1/providers/" + o.providerId() + "/conversations/" + conversationId + "/messages",
                toJson(Map.of("body", text)), 201), "$.id");
    }

    /** Gives the messages (in the order given) timestamps one minute apart in the year 2020, so the order never depends on the clock. */
    protected void spaceOut(List<String> messageIds) {
        Instant base = Instant.parse("2020-01-01T10:00:00Z");
        for (int i = 0; i < messageIds.size(); i++) {
            jdbc.update("update message set created_at = ? where id = ?::uuid", Timestamp.from(base.plusSeconds(60L * i)), messageIds.get(i));
        }
    }

    /** All ids of a paged admin list, page by page (the database is shared with other tests, so the list can be long). */
    protected List<String> allIds(Login admin, String url) throws Exception {
        List<String> ids = new ArrayList<>();
        for (int page = 0; ; page++) {
            String json = ok("GET", admin, url + (url.contains("?") ? "&" : "?") + "size=100&page=" + page, null, 200);
            List<String> part = JsonPath.read(json, "$.items[*].id");
            ids.addAll(part);
            if (page + 1 >= (Integer) JsonPath.read(json, "$.totalPages")) {
                return ids;
            }
        }
    }

    protected List<Map<String, Object>> logRows(String action, String targetId) {
        return jdbc.queryForList("select actor_account_id::text actor, actor_role, provider_id::text provider, subject_account_id::text subject, "
                + "target_type, target_id::text target, details::text details from activity_log where action = ? and target_id = ?::uuid order by id", action, targetId);
    }
}
