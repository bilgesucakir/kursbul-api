package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The pending count per course, pendingJoinCount on the course list and expiresAt on the kurum's join (doc 31). */
class CourseJoinCountsTest extends CourseJoinTestBase {

    private int pending(Login who, Org org, String courseId) throws Exception {
        String url = providerJoins(org) + "/count" + (courseId == null ? "" : "?courseId=" + courseId);
        return JsonPath.<Integer>read(ok(call(who, "GET", url, null), 200), "$.pending");
    }

    private Object listField(Org org, String courseId, String field) throws Exception {
        String list = ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/courses", null), 200);
        List<Object> found = JsonPath.read(list, "$.items[?(@.id=='" + courseId + "')]." + field);
        assertThat(found).hasSize(1);
        return found.get(0);
    }

    @Test
    void countCanBeLimitedToOneCourseAndTheCourseListCarriesTheSameNumbers() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        String code1 = enableCode(org, c1);
        String code2 = enableCode(org, c2);
        String j1 = join(plainUser(), childJoin(code1, "Ece", "Yilmaz"));
        String j2 = join(plainUser(), childJoin(code1, "Mert", "Kaya"));
        join(plainUser(), childJoin(code2, "Ada", "Demir"));

        assertThat(pending(org.owner(), org, null)).isEqualTo(3);
        assertThat(pending(org.owner(), org, c1)).isEqualTo(2);
        assertThat(pending(org.staff(), org, c2)).isEqualTo(1);
        assertThat(listField(org, c1, "pendingJoinCount")).isEqualTo(2);
        assertThat(listField(org, c2, "pendingJoinCount")).isEqualTo(1);

        // An answered join and an overdue one (older than 30 days, the job has not run) are no longer pending.
        ok(call(org.owner(), "POST", providerJoins(org) + "/" + j1 + "/reject", null), 200);
        jdbc.update("update course_join set created_at = ? where id = ?::uuid", java.sql.Timestamp.from(Instant.now().minus(Duration.ofDays(31))), j2);
        assertThat(pending(org.owner(), org, c1)).isZero();
        assertThat(pending(org.owner(), org, null)).isEqualTo(1);
        assertThat(listField(org, c1, "pendingJoinCount")).isEqualTo(0);
        assertThat(listField(org, c2, "pendingJoinCount")).isEqualTo(1);
        // The expiry test counts every overdue join of the database: do not leave this one behind.
        jdbc.update("delete from course_join where id = ?::uuid", j2);
    }

    @Test
    void aForeignCourseIsA404AndAnotherProvidersJoinsAreNotCounted() throws Exception {
        Org org = org();
        Org other = org();
        String otherCourse = course(other, "SPORTS", null);
        join(plainUser(), childJoin(enableCode(other, otherCourse), "Ece", "Yilmaz"));

        assertThat(errorCode(call(org.owner(), "GET", providerJoins(org) + "/count?courseId=" + otherCourse, null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(errorCode(call(org.staff(), "GET", providerJoins(org) + "/count?courseId=" + otherCourse, null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(pending(org.owner(), org, null)).isZero();
        // My provider id is not enough for the other side's course count either.
        assertThat(errorCode(call(other.owner(), "GET", providerJoins(org) + "/count?courseId=" + otherCourse, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(errorCode(call(plainUser(), "GET", providerJoins(org) + "/count", null), 403)).isEqualTo("FORBIDDEN");
    }

    @Test
    void theKurumsJoinHasTheRealExpiryOnlyWhilePending() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));
        String other = join(plainUser(), childJoin(code, "Mert", "Kaya"));

        String one = ok(call(org.owner(), "GET", providerJoins(org) + "/" + id, null), 200);
        Instant created = Instant.parse(JsonPath.read(one, "$.createdAt"));
        Instant expires = Instant.parse(JsonPath.read(one, "$.expiresAt"));
        assertThat(Duration.between(created, expires)).isEqualTo(Duration.ofDays(30)); // kursbul.course-joins.pending-ttl
        // The same instant as the user side shows.
        assertThat(Instant.parse(JsonPath.read(ok(call(user, "GET", myJoins(user) + "/" + id, null), 200), "$.expiresAt"))).isEqualTo(expires);
        String list = ok(call(org.owner(), "GET", providerJoins(org) + "?status=PENDING", null), 200);
        assertThat(JsonPath.<List<String>>read(list, "$.items[*].expiresAt")).hasSize(2).doesNotContainNull();

        ok(call(org.owner(), "POST", providerJoins(org) + "/" + id + "/reject", Map.of("reason", "Dolu")), 200);
        assertThat(JsonPath.<Object>read(ok(call(org.owner(), "GET", providerJoins(org) + "/" + id, null), 200), "$.expiresAt")).isNull();
        String accepted = ok(call(org.owner(), "POST", providerJoins(org) + "/" + other + "/accept", null), 200);
        assertThat(JsonPath.<Object>read(accepted, "$.expiresAt")).isNull();
        assertThat(JsonPath.<String>read(accepted, "$.status")).isEqualTo("ACCEPTED");
    }
}
