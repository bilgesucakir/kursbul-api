package com.kursbul.api.promotion;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.AdminTestBase;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Sponsor promotions, "Kampanyalar" (doc 28): the users' list (only active, in-date, ordered, in the account's language), the admin CRUD
 * with its validation, the end and delete rules, the 403 for everyone else and the activity log. All names and codes are invented.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PromotionsTest extends AdminTestBase {

    private static final String USER_URL = "/api/v1/promotions";
    private static final String ADMIN_URL = "/api/v1/admin/promotions";

    private Login admin;
    private Login user;

    @BeforeEach
    void fixture() throws Exception {
        jdbc.update("delete from promotion");
        if (admin == null) {
            admin = admin();
            user = plainUser();
        }
    }

    private static <T> T js(String json, String path) {
        return JsonPath.read(json, path);
    }

    private static Instant ago(long hours) {
        return Instant.now().minus(hours, ChronoUnit.HOURS);
    }

    private static Instant ahead(long hours) {
        return Instant.now().plus(hours, ChronoUnit.HOURS);
    }

    /** A valid body; the caller changes what it tests. */
    private static Map<String, Object> body(String sponsor, String status, Instant starts, Instant ends, int sortOrder) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sponsorName", sponsor);
        m.put("titleTr", sponsor + " TR baslik");
        m.put("titleEn", sponsor + " EN title");
        m.put("bodyTr", "Tek kullanim, sepet sinirsiz.");
        m.put("bodyEn", "One use per person.");
        m.put("code", "KURSBUL10");
        m.put("url", "https://example.test/offer");
        m.put("startsAt", starts.toString());
        m.put("endsAt", ends.toString());
        if (status != null) {
            m.put("status", status);
        }
        m.put("sortOrder", sortOrder);
        return m;
    }

    private String create(Map<String, Object> b) throws Exception {
        return read(ok("POST", admin, ADMIN_URL, toJson(b), 201), "$.id");
    }

    private List<String> userSponsors(Login who) throws Exception {
        return JsonPath.read(ok("GET", who, USER_URL, null, 200), "$[*].sponsorName");
    }

    // ---------------------------------------------------------------- the users' list

    @Test
    void aGuestGets401() throws Exception {
        assertThat(call("GET", null, USER_URL, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(call("GET", null, ADMIN_URL, null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void aUserSeesOnlyActivePromotionsInDateInOrder() throws Exception {
        create(body("Cc", "ACTIVE", ago(2), ahead(48), 3));
        create(body("Aa", "ACTIVE", ago(5), ahead(48), 1));
        create(body("Bb", "ACTIVE", ago(1), ahead(48), 1));          // same order as Aa, started later
        create(body("Hidden-expired", "ACTIVE", ago(72), ago(24), 0)); // ended yesterday
        create(body("Hidden-future", "ACTIVE", ahead(24), ahead(72), 0));
        create(body("Hidden-draft", "DRAFT", ago(2), ahead(48), 0));
        create(body("Hidden-default-draft", null, ago(2), ahead(48), 0));
        String ended = create(body("Hidden-ended", "ACTIVE", ago(2), ahead(48), 0));
        ok("POST", admin, ADMIN_URL + "/" + ended + "/end", null, 200);

        assertThat(userSponsors(user)).containsExactly("Aa", "Bb", "Cc");
        // An admin account is a signed-in account too.
        assertThat(userSponsors(admin)).containsExactly("Aa", "Bb", "Cc");
    }

    @Test
    void theAnswerIsInTheAccountsLanguageAndHasNoAdminFields() throws Exception {
        String id = create(body("Lang", "ACTIVE", ago(1), ahead(24), 0));
        Login en = plainUser();
        jdbc.update("update account set language = 'EN' where id = ?::uuid", en.accountId());

        String tr = ok("GET", user, USER_URL, null, 200);
        assertThat((String) read(tr, "$[0].title")).isEqualTo("Lang TR baslik");
        assertThat((String) read(tr, "$[0].body")).isEqualTo("Tek kullanim, sepet sinirsiz.");
        assertThat((String) read(tr, "$[0].id")).isEqualTo(id);
        assertThat((String) read(tr, "$[0].code")).isEqualTo("KURSBUL10");
        assertThat((String) read(tr, "$[0].url")).isEqualTo("https://example.test/offer");
        assertThat((String) read(tr, "$[0].endsAt")).isNotBlank();
        String eng = ok("GET", en, USER_URL, null, 200);
        assertThat((String) read(eng, "$[0].title")).isEqualTo("Lang EN title");
        assertThat((String) read(eng, "$[0].body")).isEqualTo("One use per person.");
        for (String hidden : List.of("status", "version", "titleTr", "titleEn", "createdBy", "sortOrder", "startsAt")) {
            assertThat(tr).as(hidden).doesNotContain("\"" + hidden + "\"");
        }
    }

    @Test
    void aPromotionWithoutCodeLinkOrConditionsIsShownWithNulls() throws Exception {
        Map<String, Object> b = body("Bare", "ACTIVE", ago(1), ahead(24), 0);
        b.remove("code");
        b.remove("url");
        b.remove("bodyTr");
        b.remove("bodyEn");
        create(b);
        String json = ok("GET", user, USER_URL, null, 200);
        assertThat((Object) js(json, "$[0].code")).isNull();
        assertThat((Object) js(json, "$[0].url")).isNull();
        assertThat((Object) js(json, "$[0].body")).isNull();
    }

    @Test
    void anEndedOrExpiredPromotionDisappearsAtOnce() throws Exception {
        String id = create(body("Soon", "ACTIVE", ago(1), ahead(24), 0));
        assertThat(userSponsors(user)).containsExactly("Soon");
        jdbc.update("update promotion set starts_at = now() - interval '2 hours', ends_at = now() - interval '1 second' where id = ?::uuid", id);
        assertThat(userSponsors(user)).isEmpty();
    }

    // ---------------------------------------------------------------- admin CRUD

    @Test
    void anAdminCreatesReadsListsChangesEndsAndDeletes() throws Exception {
        String json = ok("POST", admin, ADMIN_URL, toJson(body("Crud", null, ago(1), ahead(24), 7)), 201);
        String id = read(json, "$.id");
        assertThat((String) read(json, "$.status")).isEqualTo("DRAFT");
        assertThat((Integer) js(json, "$.version")).isZero();
        assertThat((Boolean) js(json, "$.shownNow")).isFalse();
        assertThat((String) read(json, "$.createdBy")).isEqualTo(admin.accountId());
        assertThat(userSponsors(user)).isEmpty();

        String got = ok("GET", admin, ADMIN_URL + "/" + id, null, 200);
        assertThat((String) read(got, "$.titleEn")).isEqualTo("Crud EN title");
        assertThat((String) read(got, "$.titleTr")).isEqualTo("Crud TR baslik");

        // Publish it with a full replace.
        Map<String, Object> change = body("Crud 2", "ACTIVE", ago(1), ahead(24), 2);
        change.put("version", 0);
        String changed = ok("PUT", admin, ADMIN_URL + "/" + id, toJson(change), 200);
        assertThat((String) read(changed, "$.status")).isEqualTo("ACTIVE");
        assertThat((String) read(changed, "$.sponsorName")).isEqualTo("Crud 2");
        assertThat((Integer) js(changed, "$.version")).isEqualTo(1);
        assertThat((Boolean) js(changed, "$.shownNow")).isTrue();
        assertThat(userSponsors(user)).containsExactly("Crud 2");

        // The list and its status filter.
        assertThat((Integer) JsonPath.read(ok("GET", admin, ADMIN_URL, null, 200), "$.totalElements")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(ok("GET", admin, ADMIN_URL + "?status=DRAFT", null, 200), "$.totalElements")).isZero();
        assertThat((Integer) JsonPath.read(ok("GET", admin, ADMIN_URL + "?status=ACTIVE", null, 200), "$.totalElements")).isEqualTo(1);
        assertThat(errorCode("GET", admin, ADMIN_URL + "?status=NOPE", null, 400)).isNotBlank();

        // An active one is not deleted, an ended one is not changed or ended again.
        assertThat(errorCode("DELETE", admin, ADMIN_URL + "/" + id, null, 409)).isEqualTo("PROMOTION_NOT_DRAFT");
        String ended = ok("POST", admin, ADMIN_URL + "/" + id + "/end", null, 200);
        assertThat((String) read(ended, "$.status")).isEqualTo("ENDED");
        assertThat(userSponsors(user)).isEmpty();
        Map<String, Object> again = body("Crud 3", "ACTIVE", ago(1), ahead(24), 2);
        again.put("version", 1);
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + id, toJson(again), 409)).isEqualTo("PROMOTION_ENDED");
        assertThat(errorCode("POST", admin, ADMIN_URL + "/" + id + "/end", null, 409)).isEqualTo("PROMOTION_NOT_ACTIVE");
        assertThat(errorCode("DELETE", admin, ADMIN_URL + "/" + id, null, 409)).isEqualTo("PROMOTION_NOT_DRAFT");

        // A draft can be ended only after it was activated, and can be deleted.
        String draft = create(body("Draft", "DRAFT", ago(1), ahead(24), 0));
        assertThat(errorCode("POST", admin, ADMIN_URL + "/" + draft + "/end", null, 409)).isEqualTo("PROMOTION_NOT_ACTIVE");
        ok("DELETE", admin, ADMIN_URL + "/" + draft, null, 204);
        assertThat(errorCode("GET", admin, ADMIN_URL + "/" + draft, null, 404)).isEqualTo("PROMOTION_NOT_FOUND");
    }

    @Test
    void aReplaceNeedsTheCurrentVersion() throws Exception {
        String id = create(body("Ver", "DRAFT", ago(1), ahead(24), 0));
        Map<String, Object> b = body("Ver", "DRAFT", ago(1), ahead(24), 0);
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + id, toJson(b), 400)).isEqualTo("VERSION_REQUIRED");
        b.put("version", 5);
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + id, toJson(b), 409)).isEqualTo("STALE_VERSION");
        b.put("version", 0);
        b.put("titleEn", "Changed title");
        ok("PUT", admin, ADMIN_URL + "/" + id, toJson(b), 200);
        // The same old version again is now stale.
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + id, toJson(b), 409)).isEqualTo("STALE_VERSION");
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + random(), toJson(b), 404)).isEqualTo("PROMOTION_NOT_FOUND");
    }

    @Test
    void validationRefusesBadInputAndCreatesNothing() throws Exception {
        Instant s = ago(1);
        Instant e = ahead(24);
        record Bad(String name, Map<String, Object> body, String code) {
        }
        java.util.function.BiFunction<String, Object, Map<String, Object>> with = (field, value) -> {
            Map<String, Object> m = body("Bad", "DRAFT", s, e, 0);
            if (value == null) {
                m.remove(field);
            } else {
                m.put(field, value);
            }
            return m;
        };
        List<Bad> bad = List.of(
                new Bad("http url", with.apply("url", "http://example.test/x"), "INVALID_URL"),
                new Bad("javascript url", with.apply("url", "javascript:alert(1)"), "INVALID_URL"),
                new Bad("ftp url", with.apply("url", "ftp://example.test/x"), "INVALID_URL"),
                new Bad("relative url", with.apply("url", "/offer"), "INVALID_URL"),
                new Bad("credentials in url", with.apply("url", "https://user:pw@example.test/"), "INVALID_URL"),
                new Bad("url with a space", with.apply("url", "https://example.test/a b"), "INVALID_URL"),
                new Bad("url too long", with.apply("url", "https://example.test/" + "a".repeat(290)), "VALIDATION_FAILED"),
                new Bad("ends before starts", with.apply("endsAt", s.minusSeconds(60).toString()), "INVALID_PROMOTION_PERIOD"),
                new Bad("ends at starts", with.apply("endsAt", s.toString()), "INVALID_PROMOTION_PERIOD"),
                new Bad("no start", with.apply("startsAt", null), "VALIDATION_FAILED"),
                new Bad("no end", with.apply("endsAt", null), "VALIDATION_FAILED"),
                new Bad("no sponsor", with.apply("sponsorName", null), "VALIDATION_FAILED"),
                new Bad("blank sponsor", with.apply("sponsorName", "   "), "VALIDATION_FAILED"),
                new Bad("sponsor too long", with.apply("sponsorName", "S".repeat(101)), "VALIDATION_FAILED"),
                new Bad("no tr title", with.apply("titleTr", null), "VALIDATION_FAILED"),
                new Bad("en title too long", with.apply("titleEn", "T".repeat(101)), "VALIDATION_FAILED"),
                new Bad("body too long", with.apply("bodyTr", "B".repeat(1001)), "VALIDATION_FAILED"),
                new Bad("code too long", with.apply("code", "C".repeat(41)), "VALIDATION_FAILED"),
                new Bad("code with a space", with.apply("code", "TWO WORDS"), "VALIDATION_FAILED"),
                new Bad("code with markup", with.apply("code", "<b>x</b>"), "VALIDATION_FAILED"),
                new Bad("negative order", with.apply("sortOrder", -1), "VALIDATION_FAILED"),
                new Bad("order too big", with.apply("sortOrder", 10000), "VALIDATION_FAILED"),
                new Bad("status ended", with.apply("status", "ENDED"), "PROMOTION_STATUS_INVALID"),
                new Bad("unknown status", with.apply("status", "SOON"), "INVALID_REQUEST"));
        for (Bad b : bad) {
            String code = errorCode("POST", admin, ADMIN_URL, toJson(b.body()), 400);
            assertThat(code).as(b.name()).isEqualTo(b.code());
        }
        assertThat(count("select count(*) from promotion")).isZero();
        // The same checks on a replace.
        String id = create(body("Ok", "DRAFT", s, e, 0));
        Map<String, Object> put = with.apply("url", "http://example.test/x");
        put.put("version", 0);
        assertThat(errorCode("PUT", admin, ADMIN_URL + "/" + id, toJson(put), 400)).isEqualTo("INVALID_URL");
        assertThat(jdbc.queryForObject("select url from promotion where id = ?::uuid", String.class, id)).isEqualTo("https://example.test/offer");
        // A sponsor name is trimmed; blank optional texts become null.
        Map<String, Object> trimmed = with.apply("sponsorName", "  Spaced  ");
        trimmed.put("bodyTr", "   ");
        trimmed.put("code", "");
        String tid = create(trimmed);
        assertThat(jdbc.queryForObject("select sponsor_name from promotion where id = ?::uuid", String.class, tid)).isEqualTo("Spaced");
        assertThat(jdbc.queryForObject("select body_tr from promotion where id = ?::uuid", String.class, tid)).isNull();
        assertThat(jdbc.queryForObject("select code from promotion where id = ?::uuid", String.class, tid)).isNull();
    }


    // ---------------------------------------------------------------- who may

    @Test
    void aUserAndAProviderManagerCannotUseTheAdminRoutes() throws Exception {
        String id = create(body("Closed", "DRAFT", ago(1), ahead(24), 0));
        Org org = org();
        Map<String, Object> put = body("Hacked", "ACTIVE", ago(1), ahead(24), 0);
        put.put("version", 0);
        for (Login who : List.of(user, org.owner(), org.staff())) {
            assertThat(errorCode("GET", who, ADMIN_URL, null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("GET", who, ADMIN_URL + "/" + id, null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("POST", who, ADMIN_URL, toJson(body("Hacked", "ACTIVE", ago(1), ahead(24), 0)), 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("PUT", who, ADMIN_URL + "/" + id, toJson(put), 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("POST", who, ADMIN_URL + "/" + id + "/end", null, 403)).isEqualTo("FORBIDDEN");
            assertThat(errorCode("DELETE", who, ADMIN_URL + "/" + id, null, 403)).isEqualTo("FORBIDDEN");
        }
        assertThat(count("select count(*) from promotion")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select sponsor_name from promotion where id = ?::uuid", String.class, id)).isEqualTo("Closed");
        assertThat(jdbc.queryForObject("select status from promotion where id = ?::uuid", String.class, id)).isEqualTo("DRAFT");
    }

    // ---------------------------------------------------------------- activity log

    @Test
    void everyAdminChangeIsInTheActivityLogWithoutValues() throws Exception {
        String id = create(body("Logged-Sponsor", "DRAFT", ago(1), ahead(24), 0));
        Map<String, Object> put = body("Logged-Sponsor", "ACTIVE", ago(1), ahead(24), 4);
        put.put("titleEn", "A different title");
        put.put("version", 0);
        ok("PUT", admin, ADMIN_URL + "/" + id, toJson(put), 200);
        ok("POST", admin, ADMIN_URL + "/" + id + "/end", null, 200);
        String draft = create(body("Logged-Draft", "DRAFT", ago(1), ahead(24), 0));
        ok("DELETE", admin, ADMIN_URL + "/" + draft, null, 204);

        List<Map<String, Object>> created = logRows("ADMIN_PROMOTION_CREATED", id);
        assertThat(created).hasSize(1);
        assertThat(created.get(0)).containsEntry("actor", admin.accountId()).containsEntry("actor_role", "ADMIN").containsEntry("target_type", "PROMOTION");
        assertThat(created.get(0).get("provider")).isNull();
        assertThat(created.get(0).get("subject")).isNull();
        assertThat((String) created.get(0).get("details")).contains("DRAFT");

        List<Map<String, Object>> changed = logRows("ADMIN_PROMOTION_CHANGED", id);
        assertThat(changed).hasSize(1);
        String details = (String) changed.get(0).get("details");
        assertThat(details).contains("titleEn", "sortOrder", "status").doesNotContain("sponsorName");

        assertThat(logRows("ADMIN_PROMOTION_ENDED", id)).hasSize(1);
        assertThat(logRows("ADMIN_PROMOTION_DELETED", draft)).hasSize(1);
        // No sponsor text, title or code in any of the entries.
        List<String> all = jdbc.queryForList("select details::text from activity_log where target_type = 'PROMOTION'", String.class);
        assertThat(all).isNotEmpty().filteredOn(d -> d != null).isNotEmpty().allSatisfy(d -> assertThat(d).doesNotContain("Logged-").doesNotContain("KURSBUL10").doesNotContain("different title"));
        // A refused call writes nothing.
        int before = count("select count(*) from activity_log where target_type = 'PROMOTION'");
        errorCode("POST", admin, ADMIN_URL + "/" + id + "/end", null, 409);
        errorCode("DELETE", admin, ADMIN_URL + "/" + random(), null, 404);
        assertThat(count("select count(*) from activity_log where target_type = 'PROMOTION'")).isEqualTo(before);
    }
}
