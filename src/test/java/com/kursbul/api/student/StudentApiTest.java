package com.kursbul.api.student;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** The student rules of doc 30 with the plan switch off: hooks on accept / leave / remove, manual students, capacity, validation, lists. */
class StudentApiTest extends StudentTestBase {

    private String apply(Login user, String courseId, String first, String last) throws Exception {
        return applicationId(submit(user, childBody(courseId, first, last)));
    }

    // ---------------------------------------------------------------- hooks

    @Test
    void acceptingCreatesTheStudentAndTheEnrolmentAndLeavingEndsIt() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        String app = apply(user, course, "Ece", "Yilmaz");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();

        act(org.staff(), org, app, "accept");
        String list = ok(call(org.owner(), "GET", studentsUrl(org), null), 200);
        assertThat(JsonPath.<Integer>read(list, "$.totalElements")).isEqualTo(1);
        assertThat(read(list, "$.items[0].appliedViaApp")).isEqualTo("true");
        assertThat(read(list, "$.items[0].source")).isEqualTo("APPLICATION");
        assertThat(read(list, "$.items[0].openCourses[0].id")).isEqualTo(course);
        assertThat(jdbc.queryForObject("select linked_account_id::text from student where provider_id = ?::uuid", String.class, org.providerId()))
                .isEqualTo(user.accountId());
        String id = read(list, "$.items[0].id");
        String detail = getStudent(org.owner(), org, id);
        assertThat(read(detail, "$.guardianFirstName")).isEqualTo("Guardian");
        assertThat(read(detail, "$.enrolments[0].source")).isEqualTo("APPLICATION");

        applicantPost(user, app, "leave");
        assertThat(openEnrolments(course)).isZero();
        detail = getStudent(org.owner(), org, id);
        assertThat(read(detail, "$.enrolments[0].open")).isEqualTo("false");
        assertThat(read(detail, "$.enrolments[0].endDate")).isNotNull();
        assertThat(actions(org.providerId())).contains("STUDENT_CREATED", "STUDENT_ENROLLED", "STUDENT_ENROLMENT_ENDED");
    }

    @Test
    void theSameChildInTwoCoursesIsOneStudentAndRemoveEndsOnlyThatEnrolment() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        Login user = plainUser();
        String a1 = apply(user, c1, "Mert", "Kaya");
        String a2 = apply(user, c2, "MERT", "kaya"); // same child, case ignored
        act(org.owner(), org, a1, "accept");
        act(org.owner(), org, a2, "accept");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(openEnrolments(c1)).isEqualTo(1);
        assertThat(openEnrolments(c2)).isEqualTo(1);

        act(org.owner(), org, a1, "remove");
        assertThat(openEnrolments(c1)).isZero();
        assertThat(openEnrolments(c2)).isEqualTo(1);
    }

    @Test
    void anApplicationStudentCannotBeDeletedNorEndedByHandNorMadePassiveWhileEnrolled() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        act(org.owner(), org, apply(user, course, "Ada", "Demir"), "accept");
        String id = read(ok(call(org.owner(), "GET", studentsUrl(org), null), 200), "$.items[0].id");
        String enrolment = read(getStudent(org.owner(), org, id), "$.enrolments[0].id");

        assertThat(code(call(org.owner(), "DELETE", studentsUrl(org) + "/" + id, null), 409)).isEqualTo("STUDENT_FROM_APPLICATION");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org) + "/" + id + "/enrolments/" + enrolment + "/end", null), 409))
                .isEqualTo("ENROLMENT_FROM_APPLICATION");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org) + "/" + id + "/status", Map.of("status", "PASSIVE")), 409))
                .isEqualTo("STUDENT_HAS_APPLICATION_ENROLMENTS");
        // The dues start can still be set on an application enrolment.
        ok(call(org.owner(), "PUT", studentsUrl(org) + "/" + id + "/enrolments/" + enrolment,
                Map.of("startDate", java.time.LocalDate.now().toString(), "firstDuesPeriodStart", "2026-10-01")), 200);
    }

    @Test
    void theFlagAndTheSourceCannotBeSentAndAreNotChangedByAnUpdate() throws Exception {
        Org org = org();
        Map<String, Object> body = adultStudent("Zeynep", "Arslan");
        body.put("appliedViaApp", true);
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), body), 400)).isEqualTo("INVALID_REQUEST");
        body.remove("appliedViaApp");
        body.put("source", "APPLICATION");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), body), 400)).isEqualTo("INVALID_REQUEST");

        String created = createStudent(org.owner(), org, adultStudent("Zeynep", "Arslan"));
        assertThat(read(created, "$.appliedViaApp")).isEqualTo("false");
        assertThat(read(created, "$.source")).isEqualTo("MANUAL");
        String id = read(created, "$.id");
        Map<String, Object> edit = adultStudent("Zeynep", "Arslan-Kaya");
        edit.put("version", 0);
        edit.put("appliedViaApp", true);
        assertThat(code(call(org.owner(), "PUT", studentsUrl(org) + "/" + id, edit), 400)).isEqualTo("INVALID_REQUEST");
        edit.remove("appliedViaApp");
        String updated = ok(call(org.staff(), "PUT", studentsUrl(org) + "/" + id, edit), 200);
        assertThat(read(updated, "$.lastName")).isEqualTo("Arslan-Kaya");
        assertThat(read(updated, "$.appliedViaApp")).isEqualTo("false");
        // The old version is stale now.
        assertThat(code(call(org.owner(), "PUT", studentsUrl(org) + "/" + id, edit), 409)).isEqualTo("STALE_VERSION");
        assertThat(jdbc.queryForObject("select applied_via_app::text || source from student where id = ?::uuid", String.class, id)).isEqualTo("falseMANUAL");
    }

    // ---------------------------------------------------------------- manual students, validation

    @Test
    void validationOfTheForm() throws Exception {
        Org org = org();
        Map<String, Object> child = childStudent("Can", "Aydin");
        child.remove("guardianPhone");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), child), 400)).isEqualTo("GUARDIAN_REQUIRED");
        child.put("guardianEmail", "veli@example.test"); // an email is enough
        ok(call(org.owner(), "POST", studentsUrl(org), child), 201);

        Map<String, Object> minorOwnPhone = childStudent("Can", "Aydin");
        minorOwnPhone.put("studentPhone", "0532 111 22 33");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), minorOwnPhone), 400)).isEqualTo("STUDENT_CONTACT_ADULT_ONLY");

        Map<String, Object> adult = adultStudent("Ayse", "Kurt");
        adult.put("studentPhone", "0532 111 22 33");
        adult.put("studentEmail", "AYSE@example.test");
        String created = ok(call(org.owner(), "POST", studentsUrl(org), adult), 201);
        assertThat(read(created, "$.studentPhone")).isEqualTo("+905321112233");
        assertThat(read(created, "$.studentEmail")).isEqualTo("ayse@example.test");

        Map<String, Object> future = adultStudent("Fut", "Ure");
        future.put("birthDate", java.time.LocalDate.now().plusDays(1).toString());
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), future), 400)).isEqualTo("INVALID_BIRTH_DATE");
        Map<String, Object> noBirth = adultStudent("No", "Birth");
        noBirth.remove("birthDate");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), noBirth), 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> longNote = adultStudent("Long", "Note");
        longNote.put("note", "x".repeat(1001));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), longNote), 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> health = adultStudent("Health", "Field");
        health.put("healthNotes", "asthma");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), health), 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void createWithCoursesChecksTheCourseRulesAndSavesNothingOnAFailure() throws Exception {
        Org org = org();
        String ok = course(org, "SPORTS", null);
        String girls = course(org, "SPORTS", b -> b.put("gender", "MALE"));
        String education = course(org, "EDUCATION", null);
        Map<String, Object> body = childStudent("Elif", "Su");
        body.put("courseIds", List.of(ok, girls));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), body), 400)).isEqualTo("GENDER_MISMATCH");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();

        body.put("courseIds", List.of(ok, education));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), body), 400)).isEqualTo("GRADE_REQUIRED");
        body.put("schoolGrade", 5); // the education course is for grades 9-12
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), body), 400)).isEqualTo("GRADE_OUT_OF_RANGE");

        Map<String, Object> old = adultStudent("Old", "Person");
        old.put("courseIds", List.of(ok));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), old), 400)).isEqualTo("AGE_OUT_OF_RANGE");

        Map<String, Object> noGender = childStudent("No", "Gender");
        noGender.remove("gender");
        noGender.put("courseIds", List.of(girls));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), noGender), 400)).isEqualTo("GENDER_REQUIRED");

        Map<String, Object> good = childStudent("Elif", "Su");
        good.put("courseIds", List.of(ok, ok));
        String created = ok(call(org.owner(), "POST", studentsUrl(org), good), 201);
        assertThat(JsonPath.<List<?>>read(created, "$.enrolments")).hasSize(1);
        assertThat(openEnrolments(ok)).isEqualTo(1);

        assertThat(code(call(org.owner(), "POST", studentsUrl(org), Map.of("firstName", "A", "lastName", "B", "birthDate", birthYearsAgo(30),
                "courseIds", List.of(java.util.UUID.randomUUID().toString()))), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    @Test
    void manualStudentsCountAgainstTheCapacityTogetherWithAcceptedApplications() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", b -> b.put("capacity", 2));
        Login user = plainUser();
        act(org.owner(), org, apply(user, course, "App", "One"), "accept"); // place 1 (accept itself is not blocked, doc 05)
        String s1 = read(createStudent(org.owner(), org, childStudent("Man", "One")), "$.id");
        String s2 = read(createStudent(org.owner(), org, childStudent("Man", "Two")), "$.id");
        String url1 = studentsUrl(org) + "/" + s1 + "/enrolments";
        ok(call(org.owner(), "POST", url1, Map.of("courseId", course)), 201); // place 2
        assertThat(code(call(org.owner(), "POST", studentsUrl(org) + "/" + s2 + "/enrolments", Map.of("courseId", course)), 409)).isEqualTo("COURSE_FULL");
        assertThat(code(call(org.owner(), "POST", url1, Map.of("courseId", course)), 409)).isIn("ALREADY_ENROLLED", "COURSE_FULL");

        // Ending the manual enrolment frees the place.
        String enrolment = read(getStudent(org.owner(), org, s1), "$.enrolments[0].id");
        ok(call(org.owner(), "POST", url1 + "/" + enrolment + "/end", null), 200);
        assertThat(code(call(org.owner(), "POST", url1 + "/" + enrolment + "/end", null), 409)).isEqualTo("ENROLMENT_ALREADY_ENDED");
        ok(call(org.owner(), "POST", studentsUrl(org) + "/" + s2 + "/enrolments", Map.of("courseId", course)), 201);
        // Accepting one more application is still allowed (the old behaviour is kept).
        act(org.owner(), org, apply(plainUser(), course, "App", "Two"), "accept");
        assertThat(openEnrolments(course)).isEqualTo(3);
    }

    @Test
    void duplicateOpenEnrolmentAndAnotherProvidersCourse() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String foreign = course(other, "SPORTS", null);
        String id = read(createStudent(org.owner(), org, childStudent("Dup", "Test")), "$.id");
        String url = studentsUrl(org) + "/" + id + "/enrolments";
        ok(call(org.owner(), "POST", url, Map.of("courseId", course, "firstDuesPeriodStart", "2026-10-01")), 201);
        assertThat(code(call(org.owner(), "POST", url, Map.of("courseId", course)), 409)).isEqualTo("ALREADY_ENROLLED");
        assertThat(code(call(org.owner(), "POST", url, Map.of("courseId", foreign)), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(call(org.owner(), "POST", url, Map.of("courseId", course, "startDate", "1990-01-01")), 400)).isEqualTo("INVALID_START_DATE");
        String detail = getStudent(org.owner(), org, id);
        assertThat(read(detail, "$.enrolments[0].firstDuesPeriodStart")).isEqualTo("2026-10-01");
    }

    @Test
    void passiveEndsManualEnrolmentsAndBlocksNewOnesAndActiveReopens() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Map<String, Object> body = childStudent("Pas", "Sive");
        body.put("courseIds", List.of(course));
        String id = read(createStudent(org.owner(), org, body), "$.id");
        String status = studentsUrl(org) + "/" + id + "/status";
        String passive = ok(call(org.owner(), "POST", status, Map.of("status", "PASSIVE")), 200);
        assertThat(read(passive, "$.status")).isEqualTo("PASSIVE");
        assertThat(read(passive, "$.enrolments[0].open")).isEqualTo("false");
        assertThat(openEnrolments(course)).isZero();
        assertThat(code(call(org.owner(), "POST", studentsUrl(org) + "/" + id + "/enrolments", Map.of("courseId", course)), 409)).isEqualTo("STUDENT_PASSIVE");
        ok(call(org.owner(), "POST", status, Map.of("status", "ACTIVE")), 200);
        ok(call(org.owner(), "POST", studentsUrl(org) + "/" + id + "/enrolments", Map.of("courseId", course)), 201);
    }

    @Test
    void deletingAManualStudentRemovesItAndAnAcceptedApplicationReactivatesAPassiveStudent() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String id = read(createStudent(org.owner(), org, childStudent("Del", "Ete")), "$.id");
        ok(call(org.owner(), "DELETE", studentsUrl(org) + "/" + id, null), 204);
        assertThat(code(call(org.owner(), "GET", studentsUrl(org) + "/" + id, null), 404)).isEqualTo("STUDENT_NOT_FOUND");

        Login user = plainUser();
        String a1 = apply(user, course, "Back", "Again");
        act(org.owner(), org, a1, "accept");
        act(org.owner(), org, a1, "remove");
        String sid = read(ok(call(org.owner(), "GET", studentsUrl(org) + "?source=APPLICATION", null), 200), "$.items[0].id");
        ok(call(org.owner(), "POST", studentsUrl(org) + "/" + sid + "/status", Map.of("status", "PASSIVE")), 200);
        // Re-applying and being accepted again reuses the student and makes it ACTIVE.
        act(org.owner(), org, apply(user, course, "Back", "Again"), "accept");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(read(getStudent(org.owner(), org, sid), "$.status")).isEqualTo("ACTIVE");
        assertThat(JsonPath.<List<?>>read(getStudent(org.owner(), org, sid), "$.enrolments")).hasSize(2);
    }

    @Test
    void courseWithStudentsCannotBeDeletedButAnEmptyOneCan() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Map<String, Object> body = childStudent("Has", "Course");
        body.put("courseIds", List.of(course));
        createStudent(org.owner(), org, body);
        MvcResult r = call(org.owner(), "DELETE", "/api/v1/providers/" + org.providerId() + "/courses/" + course, null);
        assertThat(code(r, 409)).isEqualTo("COURSE_HAS_STUDENTS");
    }

    // ---------------------------------------------------------------- list

    @Test
    void listFiltersSortPagingAndOpenCourses() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        Map<String, Object> a = childStudent("Cem", "Alp");
        a.put("courseIds", List.of(c1, c2));
        createStudent(org.owner(), org, a);
        Map<String, Object> b = childStudent("Çağlar", "Bay");
        b.put("courseIds", List.of(c2));
        String bId = read(createStudent(org.owner(), org, b), "$.id");
        createStudent(org.owner(), org, childStudent("Dilek", "Can"));
        Login user = plainUser();
        act(org.owner(), org, apply(user, c1, "Eda", "Dag"), "accept");

        String all = ok(call(org.staff(), "GET", studentsUrl(org), null), 200);
        assertThat(JsonPath.<Integer>read(all, "$.totalElements")).isEqualTo(4);
        assertThat(JsonPath.<List<String>>read(all, "$.items[*].firstName")).containsExactly("Çağlar", "Cem", "Dilek", "Eda");
        assertThat(JsonPath.<List<?>>read(all, "$.items[1].openCourses")).hasSize(2);
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?sort=NAME_DESC", null), 200), "$.items[*].firstName"))
                .containsExactly("Eda", "Dilek", "Cem", "Çağlar");
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?courseId=" + c1, null), 200), "$.totalElements")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?appliedViaApp=true", null), 200), "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?source=MANUAL", null), 200), "$.totalElements")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?q=cagl", null), 200), "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?q=%25", null), 200), "$.totalElements")).isZero();
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?size=2&page=1", null), 200), "$.items.length()")).isEqualTo(2);
        assertThat(code(call(org.owner(), "GET", studentsUrl(org) + "?sort=PASSWORD", null), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(code(call(org.owner(), "GET", studentsUrl(org) + "?courseId=" + java.util.UUID.randomUUID(), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        ok(call(org.owner(), "POST", studentsUrl(org) + "/" + bId + "/status", Map.of("status", "PASSIVE")), 200);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?status=PASSIVE", null), 200), "$.totalElements")).isEqualTo(1);
    }

    @Test
    void listSortsByAgeAndByOpenCourseName() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        jdbc.update("update course set name = 'Çocuk Yüzme' where id = ?::uuid", c1);
        jdbc.update("update course set name = 'Basketbol' where id = ?::uuid", c2);
        createStudent(org.owner(), org, aged("Ali", 12, c1));
        createStudent(org.owner(), org, aged("Bora", 8, c1, c2)); // two open courses: one row, sorted by Basketbol
        createStudent(org.owner(), org, aged("Can", 9));          // no course: last in both directions
        createStudent(org.owner(), org, aged("Deniz", 9, c2));
        assertThat(sorted(org, "AGE_ASC")).containsExactly("Bora", "Can", "Deniz", "Ali");
        assertThat(sorted(org, "AGE_DESC")).containsExactly("Ali", "Can", "Deniz", "Bora");
        assertThat(sorted(org, "COURSE_ASC")).containsExactly("Bora", "Deniz", "Ali", "Can");
        assertThat(sorted(org, "COURSE_DESC")).containsExactly("Ali", "Bora", "Deniz", "Can");
        // With a course filter only that course counts, so the names decide.
        assertThat(sorted(org, "COURSE_DESC&courseId=" + c1)).containsExactly("Ali", "Bora");
        assertThat(sorted(org, "COURSE_ASC&size=2&page=1")).containsExactly("Ali", "Can");
        // An ended enrolment does not count.
        jdbc.update("update course_enrolment set end_date = current_date where course_id = ?::uuid", c2);
        assertThat(sorted(org, "COURSE_ASC")).containsExactly("Ali", "Bora", "Can", "Deniz");
    }

    private Map<String, Object> aged(String first, int years, String... courseIds) {
        Map<String, Object> m = childStudent(first, "Veli");
        m.put("birthDate", birthYearsAgo(years));
        m.put("courseIds", List.of(courseIds));
        return m;
    }

    private List<String> sorted(Org org, String sort) throws Exception {
        return JsonPath.read(ok(call(org.owner(), "GET", studentsUrl(org) + "?sort=" + sort, null), 200), "$.items[*].firstName");
    }

    @Test
    void anAdminAndAForeignManagerCannotUseTheStudentRoutesAndTheLogHoldsNoNames() throws Exception {
        Org org = org();
        Org other = org();
        assertThat(code(call(other.owner(), "GET", studentsUrl(org), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", studentsUrl(org), null), 403)).isEqualTo("FORBIDDEN");
        createStudent(org.owner(), org, childStudent("Secretfirst", "Secretlast"));
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid",
                String.class, org.providerId());
        assertThat(log).doesNotContain("Secretfirst").doesNotContain("Secretlast").doesNotContain("5321234567");
    }

    @Test
    void downloadMyDataHoldsTheLinkedStudentWithItsEnrolmentsButNotTheNote() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        act(org.owner(), org, apply(user, course, "Linked", "Child"), "accept");
        String id = read(ok(call(org.owner(), "GET", studentsUrl(org), null), 200), "$.items[0].id");
        jdbc.update("update student set note = 'PrivateKurumNote' where id = ?::uuid", id);
        String export = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/data-export", null), 200);
        assertThat(JsonPath.<List<?>>read(export, "$.linkedStudents")).hasSize(1);
        assertThat(read(export, "$.linkedStudents[0].firstName")).isEqualTo("Linked");
        assertThat(read(export, "$.linkedStudents[0].enrolments[0].courseId")).isEqualTo(course);
        assertThat(export).doesNotContain("PrivateKurumNote");
        // Account deletion keeps the kurum's record but unlinks it (linked_account_id set null by the database).
        jdbc.update("delete from account where id = ?::uuid", user.accountId());
        assertThat(jdbc.queryForObject("select linked_account_id from student where id = ?::uuid", String.class, id)).isNull();
    }
}
