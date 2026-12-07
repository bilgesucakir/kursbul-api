package com.kursbul.api.admin;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.support.AdminTestBase;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * Admin edits (A7), deletions (A2) and the hand plan switch (A3), doc 23 section 6: the owner's rules apply, only the sent fields change,
 * every call is logged with field names and the note (never values), the email is never editable, admin accounts are protected.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminManageTest extends AdminTestBase {

    private static final String A = "/api/v1/admin";

    private Login admin;

    @BeforeEach
    void fixture() throws Exception {
        if (admin == null) {
            admin = admin();
        }
    }

    private static String edit(String note, Integer version, Map<String, Object> changes) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (note != null) {
            m.put("note", note);
        }
        if (version != null) {
            m.put("version", version);
        }
        m.put("changes", changes);
        return toJson(m);
    }

    private int version(String table, String id) {
        return jdbc.queryForObject("select version from " + table + " where id = ?::uuid", Integer.class, id);
    }

    private static Map<String, Object> changes(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    // ---------------------------------------------------------------- course

    @Test
    void aCourseEditChangesOnlyTheSentFieldsAndTheTeamSeesTheNoteButNoValues() throws Exception {
        Org o = org();
        String course = course(o, "ART", b -> b.put("description", "Kept as it was"));
        String json = ok("PATCH", admin, A + "/courses/" + course,
                edit("Fiyat bilgisi düzeltildi", version("course", course), changes("name", "Admin Adı", "priceNotes", "Malzeme dahil")), 200);
        assertThat(read(json, "$.name")).isEqualTo("Admin Adı");
        assertThat(read(json, "$.description")).isEqualTo("Kept as it was");
        assertThat(read(json, "$.status")).isEqualTo("PUBLISHED");

        List<Map<String, Object>> rows = logRows("ADMIN_EDITED", course);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("actor", admin.accountId()).containsEntry("actor_role", "ADMIN").containsEntry("provider", o.providerId())
                .containsEntry("target_type", "COURSE");
        assertThat((String) rows.get(0).get("details")).contains("\"name\"", "\"priceNotes\"", "Fiyat bilgisi düzeltildi")
                .doesNotContain("Admin Adı", "Malzeme dahil");
        String history = ok("GET", o.staff(), "/api/v1/providers/" + o.providerId() + "/activity?actorKind=ADMIN", null, 200);
        assertThat(history).contains("ADMIN_EDITED", "Fiyat bilgisi düzeltildi");
    }

    @Test
    void anAdminEditsTheCourseDiscountWithTheOwnersRules() throws Exception {
        Org o = org();
        String course = course(o, "ART", null); // free
        int v = version("course", course);
        // A free course cannot have a discount.
        assertThat(errorCode("PATCH", admin, A + "/courses/" + course,
                edit("x", v, changes("discountType", "PERCENT", "discountValue", 10)), 400)).isEqualTo("DISCOUNT_ON_FREE_COURSE");
        // Price and discount together: 25 percent of 200 is 150.
        String json = ok("PATCH", admin, A + "/courses/" + course, edit("Indirim eklendi", v,
                changes("free", false, "priceAmount", 200, "billingPeriod", "MONTHLY", "discountType", "PERCENT", "discountValue", 25)), 200);
        assertThat(read(json, "$.discountType")).isEqualTo("PERCENT");
        assertThat(Double.parseDouble(read(json, "$.discountedPriceAmount"))).isEqualTo(150.0);
        assertThat(read(json, "$.hasActiveDiscount")).isEqualTo("true");
        List<Map<String, Object>> rows = logRows("ADMIN_EDITED", course);
        assertThat((String) rows.get(0).get("details")).contains("discountType", "discountValue");
        // The owner's codes.
        int v2 = version("course", course);
        assertThat(errorCode("PATCH", admin, A + "/courses/" + course, edit("x", v2, changes("discountValue", 100)), 400))
                .isEqualTo("INVALID_DISCOUNT");
        assertThat(errorCode("PATCH", admin, A + "/courses/" + course, edit("x", v2, changes("discountType", null)), 400))
                .isEqualTo("DISCOUNT_INCONSISTENT");
        // Removing the discount: both fields cleared.
        String cleared = ok("PATCH", admin, A + "/courses/" + course,
                edit("Indirim kalktı", v2, changes("discountType", null, "discountValue", null)), 200);
        assertThat(read(cleared, "$.hasActiveDiscount")).isEqualTo("false");
        assertThat(count("select count(*) from activity_log where action = 'COURSE_DISCOUNT_CHANGED' and target_id = ?::uuid", course))
                .isEqualTo(2);
    }

    @Test
    void aSportsCourseRoundTripsAndTheOwnersRulesStillApply() throws Exception {
        Org o = org();
        String sports = course(o, "SPORTS", b -> {
            b.put("gender", "FEMALE");
            b.put("tryoutRequired", true);
        });
        ok("PATCH", admin, A + "/courses/" + sports, edit("Kontenjan", version("course", sports), changes("capacity", 25)), 200);
        assertThat(jdbc.queryForObject("select capacity from course where id = ?::uuid", Integer.class, sports)).isEqualTo(25);
        assertThat(jdbc.queryForObject("select gender from course where id = ?::uuid", String.class, sports)).isEqualTo("FEMALE");

        String art = course(o, "ART", null);
        int v = version("course", art);
        // The type rules of doc 16: a tryout is for sports only.
        assertThat(errorCode("PATCH", admin, A + "/courses/" + art, edit("x", v, changes("tryoutRequired", true)), 400)).isEqualTo("TRYOUT_SPORTS_ONLY");
        // Bean validation of the owner's request.
        assertThat(errorCode("PATCH", admin, A + "/courses/" + art, edit("x", v, changes("name", "")), 400)).isEqualTo("VALIDATION_FAILED");
        // A stale version.
        assertThat(call("PATCH", admin, A + "/courses/" + art, edit("x", v + 5, changes("name", "Stale"))).getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, art)).isNotEqualTo("Stale");
        assertThat(logRows("ADMIN_EDITED", art)).isEmpty();
    }

    @Test
    void theEditBodyIsChecked() throws Exception {
        Org o = org();
        String course = course(o, "MUSIC", null);
        int v = version("course", course);
        String url = A + "/courses/" + course;
        assertThat(errorCode("PATCH", admin, url, edit(null, v, changes("name", "No note")), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("PATCH", admin, url, edit("   ", v, changes("name", "Blank note")), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("PATCH", admin, url, edit("x".repeat(501), v, changes("name", "Long note")), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("PATCH", admin, url, edit("x", v, changes("status", "DRAFT")), 400)).isEqualTo("UNKNOWN_FIELD");
        assertThat(errorCode("PATCH", admin, url, edit("x", v, changes("providerId", o.providerId())), 400)).isEqualTo("UNKNOWN_FIELD");
        assertThat(errorCode("PATCH", admin, url, edit("x", v, changes("version", 0)), 400)).isEqualTo("UNKNOWN_FIELD");
        assertThat(errorCode("PATCH", admin, url, "{\"note\":\"x\",\"version\":" + v + ",\"changes\":[1]}", 400)).isEqualTo("INVALID_REQUEST");
        assertThat(errorCode("PATCH", admin, url, "{\"note\":\"x\",\"version\":" + v + ",\"changes\":{},\"extra\":1}", 400)).isEqualTo("INVALID_REQUEST");
        String name = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, course);
        assertThat(errorCode("PATCH", admin, url, edit("x", v, changes("name", name)), 409)).isEqualTo("NO_CHANGES");
        assertThat(errorCode("PATCH", admin, url, edit("x", v, changes()), 409)).isEqualTo("NO_CHANGES");
        assertThat(logRows("ADMIN_EDITED", course)).isEmpty();
    }

    // ---------------------------------------------------------------- account, provider, location

    @Test
    void anAccountEditChangesNameAndPhoneButNeverTheEmailAndNeverAnAdmin() throws Exception {
        Login u = plainUser();
        String json = ok("PATCH", admin, A + "/accounts/" + u.accountId(), edit("Yazım hatası", null, changes("firstName", "Ayşe", "phone", "0532 000 00 00")), 200);
        assertThat(read(json, "$.account.firstName")).isEqualTo("Ayşe");
        assertThat(read(json, "$.account.email")).isEqualTo(u.email());
        List<Map<String, Object>> rows = logRows("ADMIN_EDITED", u.accountId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("subject", u.accountId()).containsEntry("target_type", "ACCOUNT");
        assertThat(rows.get(0).get("provider")).isNull();
        assertThat((String) rows.get(0).get("details")).contains("firstName", "phone").doesNotContain("Ayşe", "0532");

        assertThat(errorCode("PATCH", admin, A + "/accounts/" + u.accountId(), edit("x", null, changes("email", "new@example.test")), 400))
                .isEqualTo("UNKNOWN_FIELD");
        assertThat(errorCode("PATCH", admin, A + "/accounts/" + u.accountId(), edit("x", null, changes("birthDate", "2000-01-01")), 400))
                .isEqualTo("UNKNOWN_FIELD");
        assertThat(jdbc.queryForObject("select email::text from account where id = ?::uuid", String.class, u.accountId())).isEqualTo(u.email());

        Login otherAdmin = admin();
        assertThat(errorCode("PATCH", admin, A + "/accounts/" + otherAdmin.accountId(), edit("x", null, changes("firstName", "Nope")), 409))
                .isEqualTo("ADMIN_ACCOUNT_PROTECTED");
        assertThat(errorCode("PATCH", admin, A + "/accounts/" + admin.accountId(), edit("x", null, changes("firstName", "Nope")), 409))
                .isEqualTo("ADMIN_ACCOUNT_PROTECTED");
    }

    @Test
    void aProviderAndALocationEditAreScopedToTheProviderAndALocationOfAnotherProviderIs404() throws Exception {
        Org o = org();
        String json = ok("PATCH", admin, A + "/providers/" + o.providerId(),
                edit("Açıklama güncellendi", version("provider", o.providerId()), changes("description", "Yeni açıklama")), 200);
        assertThat(read(json, "$.description")).isEqualTo("Yeni açıklama");
        assertThat(logRows("ADMIN_EDITED", o.providerId()).get(0)).containsEntry("provider", o.providerId()).containsEntry("target_type", "PROVIDER");

        String location = jdbc.queryForObject("select id::text from location where provider_id = ?::uuid limit 1", String.class, o.providerId());
        String loc = ok("PATCH", admin, A + "/providers/" + o.providerId() + "/locations/" + location,
                edit("Etiket", version("location", location), changes("label", "Ana salon B")), 200);
        assertThat(read(loc, "$.label")).isEqualTo("Ana salon B");
        assertThat(logRows("ADMIN_EDITED", location).get(0)).containsEntry("provider", o.providerId()).containsEntry("target_type", "LOCATION");

        Org other = org();
        assertThat(call("PATCH", admin, A + "/providers/" + other.providerId() + "/locations/" + location,
                edit("x", version("location", location), changes("label", "Stolen"))).getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select label from location where id = ?::uuid", String.class, location)).isEqualTo("Ana salon B");
    }

    @Test
    void aProviderEditKeepsTheWorkingHoursUnlessItSetsThemAndTheOwnersRulesApply() throws Exception {
        Org o = org();
        String url = A + "/providers/" + o.providerId();
        List<Object> days = new java.util.ArrayList<>();
        for (String d : List.of("MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY")) {
            Map<String, Object> day = new LinkedHashMap<>();
            day.put("day", d);
            day.put("open", true);
            day.put("opensAt", "12:00");
            day.put("closesAt", "18:00");
            days.add(day);
        }
        Map<String, Object> hours = changes("days", days, "publicHolidaysClosed", true);
        String set = ok("PATCH", admin, url, edit("Saatler eklendi", version("provider", o.providerId()), changes("workingHours", hours)), 200);
        assertThat(read(set, "$.workingHours.days[0].opensAt")).isEqualTo("12:00");
        assertThat(read(set, "$.workingHours.publicHolidaysClosed")).isEqualTo("true");

        // An edit of another field keeps the hours.
        String other = ok("PATCH", admin, url, edit("Not", version("provider", o.providerId()), changes("description", "Yeni")), 200);
        assertThat(read(other, "$.workingHours.days[6].closesAt")).isEqualTo("18:00");
        assertThat(read(other, "$.workingHours.publicHolidaysClosed")).isEqualTo("true");

        // The owner's rules apply: 6 days is refused.
        Map<String, Object> six = changes("days", days.subList(0, 6), "publicHolidaysClosed", true);
        assertThat(errorCode("PATCH", admin, url, edit("x", version("provider", o.providerId()), changes("workingHours", six)), 400))
                .isEqualTo("WORKING_HOURS_INVALID");

        // null clears them.
        String cleared = ok("PATCH", admin, url, edit("Temizlendi", version("provider", o.providerId()), changes("workingHours", null)), 200);
        assertThat(jdbc.queryForObject("select count(*) from provider_working_day where provider_id = ?::uuid", Integer.class, o.providerId())).isZero();
        assertThat(cleared).contains("\"workingHours\":null");
    }

    // ---------------------------------------------------------------- deletions

    @Test
    void aCourseWithoutApplicationsIsDeletedAndOneWithApplicationsIsRefused() throws Exception {
        Org o = org();
        String empty = course(o, "ART", null);
        String json = ok("DELETE", admin, A + "/courses/" + empty, "{\"note\":\"Yinelenen kurs\"}", 200);
        assertThat(read(json, "$.targetType")).isEqualTo("COURSE");
        assertThat(count("select count(*) from course where id = ?::uuid", empty)).isZero();
        assertThat(logRows("ADMIN_COURSE_DELETED", empty).get(0)).containsEntry("provider", o.providerId()).containsEntry("actor_role", "ADMIN");

        String used = course(o, "ART", null);
        submit(plainUser(), childBody(used, "Deniz", "Kaya"));
        assertThat(errorCode("DELETE", admin, A + "/courses/" + used, null, 409)).isEqualTo("COURSE_HAS_APPLICATIONS");
        assertThat(count("select count(*) from course where id = ?::uuid", used)).isEqualTo(1);
    }

    @Test
    void anAccountIsDeletedLikeItsOwnDeletionAndTheEntrySurvivesWithoutASubject() throws Exception {
        Org o = org();
        String course = course(o, "ART", null);
        Login u = plainUser();
        submit(u, childBody(course, "Ece", "Demir"));
        String json = ok("DELETE", admin, A + "/accounts/" + u.accountId(), "{\"note\":\"Kişi istedi\"}", 200);
        assertThat(read(json, "$.removed.applications")).isEqualTo("1");
        assertThat(count("select count(*) from account where id = ?::uuid", u.accountId())).isZero();
        assertThat(count("select count(*) from application where account_id = ?::uuid", u.accountId())).isZero();
        List<Map<String, Object>> rows = logRows("ADMIN_ACCOUNT_DELETED", u.accountId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("subject")).isNull();
        assertThat(rows.get(0)).containsEntry("actor", admin.accountId());

        // Protected: admins (also oneself), and the only owner of a provider.
        assertThat(errorCode("DELETE", admin, A + "/accounts/" + admin().accountId(), null, 409)).isEqualTo("ADMIN_ACCOUNT_PROTECTED");
        assertThat(errorCode("DELETE", admin, A + "/accounts/" + admin.accountId(), null, 409)).isEqualTo("ADMIN_ACCOUNT_PROTECTED");
        assertThat(errorCode("DELETE", admin, A + "/accounts/" + o.owner().accountId(), null, 409)).isEqualTo("SOLE_PROVIDER_OWNER");
        assertThat(count("select count(*) from account where id = ?::uuid", o.owner().accountId())).isEqualTo(1);
        // The deleted person's token no longer works.
        assertThat(call("GET", u, "/api/v1/accounts/" + u.accountId(), null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void aProviderIsDeletedWithEverythingAndTheEntryIsNotScopedToIt() throws Exception {
        Org o = org();
        String course = course(o, "ART", null);
        String application = applicationId(submit(plainUser(), childBody(course, "Can", "Arslan")));
        String json = ok("DELETE", admin, A + "/providers/" + o.providerId(), "{}", 200);
        assertThat(read(json, "$.removed.courses")).isEqualTo("1");
        assertThat(read(json, "$.removed.applications")).isEqualTo("1");
        assertThat(read(json, "$.removed.locations")).isEqualTo("1");
        assertThat(count("select count(*) from provider where id = ?::uuid", o.providerId())).isZero();
        assertThat(count("select count(*) from course where id = ?::uuid", course)).isZero();
        assertThat(count("select count(*) from application where id = ?::uuid", application)).isZero();
        List<Map<String, Object>> rows = logRows("ADMIN_PROVIDER_DELETED", o.providerId());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("provider")).isNull();
        // The managers' accounts stay.
        assertThat(count("select count(*) from account where id = ?::uuid", o.owner().accountId())).isEqualTo(1);
        assertThat(errorCode("DELETE", admin, A + "/providers/" + o.providerId(), null, 404)).isEqualTo("PROVIDER_NOT_FOUND");
    }

    // ---------------------------------------------------------------- plan (A3)

    @Test
    void thePlanOfARunningMembershipIsSwitchedByHandOnly() throws Exception {
        Org o = org();
        String url = A + "/providers/" + o.providerId() + "/membership/plan";
        // Free period or nothing: there is no membership to switch (no admin grant, Q57).
        assertThat(errorCode("POST", admin, url, "{\"plan\":\"PRO\",\"note\":\"Satın alma gelmedi\"}", 409)).isEqualTo("NO_RUNNING_MEMBERSHIP");

        UUID membership = UUID.randomUUID();
        jdbc.update("""
                insert into provider_membership (id, provider_id, plan_id, source, status, store_original_transaction_id, store_product_id, starts_at, expires_at)
                values (?, ?::uuid, (select id from plan where code = 'STARTER'), 'APP_STORE', 'ACTIVE', ?, 'test.product', now() - interval '1 day', now() + interval '20 days')
                """, membership, o.providerId(), "admin-plan-" + membership);
        String json = ok("POST", admin, url, "{\"plan\":\"PRO\",\"note\":\"Yanlış ürün geldi\"}", 200);
        assertThat(read(json, "$.membership.planCode")).isEqualTo("PRO");
        assertThat(jdbc.queryForObject("select p.code from provider_membership m join plan p on p.id = m.plan_id where m.id = ?", String.class, membership))
                .isEqualTo("PRO");
        List<Map<String, Object>> rows = logRows("ADMIN_PLAN_CHANGED", membership.toString());
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("provider", o.providerId()).containsEntry("target_type", "PROVIDER_MEMBERSHIP");
        assertThat((String) rows.get(0).get("details")).contains("\"from\": \"STARTER\"", "\"to\": \"PRO\"", "Yanlış ürün geldi");

        assertThat(errorCode("POST", admin, url, "{\"plan\":\"PRO\",\"note\":\"again\"}", 409)).isEqualTo("PLAN_ALREADY_SET");
        assertThat(errorCode("POST", admin, url, "{\"plan\":\"FREE_PERIOD\",\"note\":\"x\"}", 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(errorCode("POST", admin, url, "{\"plan\":\"STARTER\"}", 400)).isEqualTo("VALIDATION_FAILED");
    }
}
