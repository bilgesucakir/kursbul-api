package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The course space for accounts linked to a student with an open enrolment (doc 31, "Course space"): no application needed. */
class CourseJoinSpaceAccessTest extends CourseJoinTestBase {

    private String announce(Org org, String course, String title) throws Exception {
        return read(ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + course + "/announcements",
                Map.of("title", title, "body", "Body of " + title)), 201), "$.id");
    }

    private String event(Org org, String course, String title) throws Exception {
        return read(ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/courses/" + course + "/events",
                Map.of("title", title, "startsAt", Instant.now().plus(Duration.ofDays(3)).toString())), 201), "$.id");
    }

    private String space(Login who, String course) {
        return "/api/v1/accounts/" + who.accountId() + "/courses/" + course;
    }

    @Test
    void anAcceptedJoinOpensTheSpaceAndALeftEnrolmentClosesIt() throws Exception {
        Org org = org();
        String course = course(org, "ART", null);
        String code = enableCode(org, course);
        String ann = announce(org, course, "Before the join");
        String ev = event(org, course, "Camp");
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));

        // Pending: the same 404 as for a course that does not exist.
        String missing = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/courses/" + java.util.UUID.randomUUID() + "/announcements", null), 404);
        assertThat(ok(call(user, "GET", space(user, course) + "/announcements", null), 404)).isEqualTo(missing);
        assertThat(ok(call(user, "GET", space(user, course) + "/events/" + ev, null), 404)).isEqualTo(missing);

        String accepted = accept(org.owner(), org, id, null);
        String studentId = read(accepted, "$.studentId");
        List<String> titles = JsonPath.read(ok(call(user, "GET", space(user, course) + "/announcements", null), 200), "$.items[*].title");
        assertThat(titles).containsExactly("Before the join");
        assertThat(read(ok(call(user, "GET", space(user, course) + "/announcements/" + ann, null), 200), "$.title")).isEqualTo("Before the join");
        assertThat(read(ok(call(user, "GET", space(user, course) + "/events/" + ev, null), 200), "$.title")).isEqualTo("Camp");
        ok(call(user, "POST", space(user, course) + "/announcements/" + ann + "/read", null), 204);
        // The combined upcoming list holds the event, too.
        assertThat(JsonPath.<List<String>>read(ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/events", null), 200), "$.items[*].title"))
                .containsExactly("Camp");
        // Another course of the provider stays closed, and so does a stranger.
        assertThat(errorCode(call(user, "GET", space(user, course(org, "ART", null)) + "/announcements", null), 404)).isEqualTo("COURSE_NOT_FOUND");
        Login stranger = plainUser();
        ok(call(stranger, "GET", space(stranger, course) + "/announcements", null), 404);

        // New posts tell the linked account (once), and read counts count it as audience.
        announce(org, course, "After the join");
        assertThat(notifications(user.accountId(), "NEW_ANNOUNCEMENT")).isEqualTo(1);
        assertThat(notifications(stranger.accountId(), "NEW_ANNOUNCEMENT")).isZero();

        // The enrolment ends (the student leaves): the access ends at once.
        jdbc.update("update course_enrolment set end_date = start_date where course_id = ?::uuid and student_id = ?::uuid", course, studentId);
        ok(call(user, "GET", space(user, course) + "/announcements", null), 404);
        ok(call(user, "GET", space(user, course) + "/events/" + ev, null), 404);
        assertThat(JsonPath.<List<?>>read(ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/events", null), 200), "$.items")).isEmpty();
    }

    @Test
    void aHandAddedStudentOfALinkedAccountSeesTheSpaceToo() throws Exception {
        Org org = org();
        String course = course(org, "ART", null);
        announce(org, course, "Hello");
        Login user = plainUser();
        String code = enableCode(org, course);
        String id = join(user, childJoin(code, "Mert", "Kaya"));
        String studentId = read(accept(org.owner(), org, id, null), "$.studentId");
        // Leave this course, then the kurum enrols the same student by hand in a second one.
        String second = course(org, "ART", null);
        announce(org, second, "Second course");
        ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students/" + studentId + "/enrolments", Map.of("courseId", second)), 201);
        assertThat(JsonPath.<List<String>>read(ok(call(user, "GET", space(user, second) + "/announcements", null), 200), "$.items[*].title"))
                .containsExactly("Second course");
        // A student that is not linked to any account gives nobody access.
        Login other = plainUser();
        ok(call(other, "GET", space(other, second) + "/announcements", null), 404);
    }
}
