package com.kursbul.api.dues;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The payment reminder setting of a MONTHLY course (doc 33 section 17): get, set, change, turn off, the validation, the monthly-only rule, clearing when the
 * billing period changes, the answer of the dues list, access and the activity log.
 */
class DuesReminderApiTest extends DuesTestBase {

    private String reminderUrl(Org org, String course) {
        return url(org, course) + "/reminder";
    }

    private Map<String, Object> days(Object start, Object end) {
        Map<String, Object> m = new LinkedHashMap<>();
        if (start != null) {
            m.put("startDay", start);
        }
        if (end != null) {
            m.put("endDay", end);
        }
        return m;
    }

    private void assertReminder(String json, boolean enabled, Integer start, Integer end) {
        assertThat(JsonPath.<Boolean>read(json, "$.enabled")).isEqualTo(enabled);
        assertThat(JsonPath.<Integer>read(json, "$.startDay")).isEqualTo(start);
        assertThat(JsonPath.<Integer>read(json, "$.endDay")).isEqualTo(end);
    }

    /** A course update through the API: the same course with another billing period (or free). */
    private void updateCourse(Org org, String course, boolean free, String billing) throws Exception {
        String current = ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/courses/" + course, null), 200);
        Map<String, Object> body = courseBody("SPORTS", read(current, "$.name"));
        body.put("ageMin", 5);
        body.put("ageMax", 80);
        body.put("version", JsonPath.<Integer>read(current, "$.version"));
        if (free) {
            body.put("free", true);
        } else {
            body.put("free", false);
            body.put("priceAmount", 100);
            body.put("billingPeriod", billing);
        }
        ok(call(org.owner(), "PUT", "/api/v1/providers/" + org.providerId() + "/courses/" + course, body), 200);
    }

    @Test
    void offByDefaultThenSetChangedAndTurnedOffAndTheListCarriesIt() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String url = reminderUrl(org, course);

        assertReminder(ok(call(org.owner(), "GET", url, null), 200), false, null, null);
        assertThat(JsonPath.<Boolean>read(ok(call(org.owner(), "GET", url(org, course), null), 200), "$.reminder.enabled")).isFalse();

        assertReminder(ok(call(org.owner(), "PUT", url, days(1, 5)), 200), true, 1, 5);
        assertReminder(ok(call(org.staff(), "GET", url, null), 200), true, 1, 5);
        String list = ok(call(org.owner(), "GET", url(org, course), null), 200);
        assertThat(JsonPath.<Boolean>read(list, "$.reminder.enabled")).isTrue();
        assertThat(JsonPath.<Integer>read(list, "$.reminder.startDay")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(list, "$.reminder.endDay")).isEqualTo(5);

        // STAFF may change it; start equal to end and 31 are fine.
        assertReminder(ok(call(org.staff(), "PUT", url, days(10, 10)), 200), true, 10, 10);
        assertReminder(ok(call(org.owner(), "PUT", url, days(28, 31)), 200), true, 28, 31);
        assertThat(jdbc.queryForObject("select dues_reminder_start_day || '-' || dues_reminder_end_day from course where id = ?::uuid", String.class, course))
                .isEqualTo("28-31");

        ok(call(org.owner(), "DELETE", url, null), 204);
        assertReminder(ok(call(org.owner(), "GET", url, null), 200), false, null, null);
        ok(call(org.owner(), "DELETE", url, null), 204); // already off: still 204

        // Set, change and clear are in the activity log (the days only); the second DELETE logged nothing.
        List<String> log = actions(org.providerId()).stream().filter(a -> a.startsWith("DUES_REMINDER")).toList();
        assertThat(log).containsExactly("DUES_REMINDER_SET", "DUES_REMINDER_SET", "DUES_REMINDER_SET", "DUES_REMINDER_CLEARED");
    }

    @Test
    void setAndClearDoNotChangeTheCourseVersion() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        int before = jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, course);
        ok(call(org.owner(), "PUT", reminderUrl(org, course), days(1, 5)), 200);
        ok(call(org.owner(), "DELETE", reminderUrl(org, course), null), 204);
        assertThat(jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, course)).isEqualTo(before);
    }

    @Test
    void badDaysAreValidationErrorsAndUnknownFieldsAreRefused() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String url = reminderUrl(org, course);
        for (Map<String, Object> bad : List.of(days(0, 5), days(1, 32), days(6, 5), days(-1, 3), days(null, 5), days(1, null), days(null, null))) {
            assertThat(code(call(org.owner(), "PUT", url, bad), 400)).as(bad.toString()).isEqualTo("VALIDATION_FAILED");
        }
        Map<String, Object> extra = days(1, 5);
        extra.put("enabled", true);
        assertThat(code(call(org.owner(), "PUT", url, extra), 400)).isEqualTo("INVALID_REQUEST");
        assertReminder(ok(call(org.owner(), "GET", url, null), 200), false, null, null);
    }

    @Test
    void onlyAMonthlyCourseWithAidatMayHaveAReminder() throws Exception {
        Org org = org();
        for (String billing : List.of("YEARLY", "PER_TERM", "PER_SESSION", "ONE_TIME")) {
            String course = paid(org, billing, "100");
            assertThat(code(call(org.owner(), "PUT", reminderUrl(org, course), days(1, 5)), 400)).as(billing).isEqualTo("DUES_REMINDER_MONTHLY_ONLY");
            assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, course), null), 200), false, null, null);
        }
        String free = course(org, "SPORTS", b -> {
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        assertThat(code(call(org.owner(), "PUT", reminderUrl(org, free), days(1, 5)), 400)).isEqualTo("DUES_REMINDER_MONTHLY_ONLY");
        assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, free), null), 200), false, null, null);
        // Turning off on a course that never had it is fine.
        ok(call(org.owner(), "DELETE", reminderUrl(org, free), null), 204);
    }

    @Test
    void theReminderIsClearedWhenTheBillingPeriodChangesAwayFromMonthlyOrTheCourseBecomesFree() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        ok(call(org.owner(), "PUT", reminderUrl(org, course), days(1, 5)), 200);

        // An edit that keeps the course monthly keeps the reminder.
        updateCourse(org, course, false, "MONTHLY");
        assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, course), null), 200), true, 1, 5);

        updateCourse(org, course, false, "YEARLY");
        assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, course), null), 200), false, null, null);
        assertThat(jdbc.queryForObject("select count(*) from course where id = ?::uuid and dues_reminder_start_day is null and dues_reminder_end_day is null",
                Integer.class, course)).isEqualTo(1);

        // Back to monthly: it stays off until the kurum sets it again. Then the course becomes free.
        updateCourse(org, course, false, "MONTHLY");
        assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, course), null), 200), false, null, null);
        ok(call(org.owner(), "PUT", reminderUrl(org, course), days(3, 7)), 200);
        updateCourse(org, course, true, null);
        assertReminder(ok(call(org.owner(), "GET", reminderUrl(org, course), null), 200), false, null, null);

        long cleared = actions(org.providerId()).stream().filter("DUES_REMINDER_CLEARED"::equals).count();
        assertThat(cleared).isEqualTo(2);
    }

    @Test
    void accessIsTheSameAsDuesAndForeignIdsAreRefused() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String otherCourse = paid(other, "MONTHLY", "100");
        String url = reminderUrl(org, course);
        Login user = plainUser();
        for (String method : List.of("GET", "PUT", "DELETE")) {
            Object body = method.equals("PUT") ? days(1, 5) : null;
            assertThat(call(null, method, url, body).getResponse().getStatus()).as("anonymous " + method).isEqualTo(401);
            assertThat(call(user, method, url, body).getResponse().getStatus()).as("user " + method).isEqualTo(403);
            assertThat(call(other.owner(), method, url, body).getResponse().getStatus()).as("foreign owner " + method).isEqualTo(403);
            assertThat(call(admin(), method, url, body).getResponse().getStatus()).as("admin " + method).isEqualTo(403);
            // My provider id with a course of another provider: 404.
            String foreign = reminderUrl(org, otherCourse);
            assertThat(code(call(org.owner(), method, foreign, body), 404)).as("foreign course " + method).isEqualTo("COURSE_NOT_FOUND");
        }
        assertReminder(ok(call(other.owner(), "GET", reminderUrl(other, otherCourse), null), 200), false, null, null);
    }
}
