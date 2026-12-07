package com.kursbul.api.coursejoin;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.service.coursejoin.CourseJoinExpiryService;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Join codes and pending joins with the plan switch off (doc 31): lookup, join rules, withdraw, accept (new and matched), capacity, reject, expiry, lists, privacy. */
class CourseJoinTest extends CourseJoinTestBase {

    @Autowired
    private CourseJoinExpiryService expiry;

    private String adultCourse(Org org) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("ageMin", 18);
            b.put("ageMax", 60);
        });
    }

    private String handStudent(Org org, String first, String last, int years, String guardianPhone) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(years));
        m.put("gender", "FEMALE");
        if (years < 18) {
            m.put("guardianFirstName", "Other");
            m.put("guardianLastName", "Parent");
            m.put("guardianPhone", guardianPhone);
            m.put("guardianRelationship", "FATHER");
        }
        return read(ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students", m), 201), "$.id");
    }

    private String studentJson(Org org, String studentId) throws Exception {
        return ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/students/" + studentId, null), 200);
    }

    private MvcResultHolder act(Org org, String joinId, String action, Object body) throws Exception {
        return new MvcResultHolder(call(org.owner(), "POST", providerJoins(org) + "/" + joinId + "/" + action, body));
    }

    private record MvcResultHolder(org.springframework.test.web.servlet.MvcResult result) {
        String code(int status) throws Exception {
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(status);
            return JsonPath.read(result.getResponse().getContentAsString(), "$.code");
        }
    }

    // ---------------------------------------------------------------- lookup

    @Test
    void lookupShowsTheCourseAndTheFormFields() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", b -> b.put("gender", "FEMALE"));
        String edu = course(org, "EDUCATION", null);
        Login user = plainUser();
        String json = ok(lookup(user, enableCode(org, course)), 200);
        assertThat(read(json, "$.courseId")).isEqualTo(course);
        assertThat(read(json, "$.courseType")).isEqualTo("SPORTS");
        assertThat(read(json, "$.gender")).isEqualTo("FEMALE");
        assertThat(read(json, "$.genderRequired")).isEqualTo("true");
        assertThat(read(json, "$.gradeRequired")).isEqualTo("false");
        assertThat(read(json, "$.ageMin")).isEqualTo("8");
        assertThat(read(json, "$.providerName")).isNotBlank();
        String e = ok(lookup(user, enableCode(org, edu).toLowerCase()), 200); // lower case is fine
        assertThat(read(e, "$.gradeRequired")).isEqualTo("true");
        assertThat(read(e, "$.gradeMin")).isEqualTo("9");
        assertThat(JsonPath.<Object>read(e, "$.ageMin")).isNull();
    }

    @Test
    void aWrongExpiredOrDisabledCodeAreOneAndTheSameAnswer() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        String c3 = course(org, "SPORTS", null);
        String disabled = enableCode(org, c1);
        ok(call(org.owner(), "PUT", codeUrl(org, c1), Map.of("expiresAt", inDays(5), "enabled", false)), 200);
        String expired = enableCode(org, c2);
        jdbc.update("update course_join_code set expires_at = now() - interval '1 minute' where course_id = ?::uuid", c2);
        String held = enableCode(org, c3);
        jdbc.update("update course set admin_hold_at = now() where id = ?::uuid", c3); // taken down by an admin
        Login user = plainUser();

        String wrong = ok(lookup(user, "ABCDEFGH"), 404);
        assertThat(read(wrong, "$.code")).isEqualTo("JOIN_CODE_NOT_FOUND");
        for (String code : new String[] {disabled, expired, held, "short", "AAAAAAA0", "ABCD EFGH IJKL"}) {
            assertThat(ok(lookup(user, code), 404)).as(code).isEqualTo(wrong);
        }
        // Joining answers the same way, and nothing is saved.
        assertThat(ok(joinRaw(user, adultJoin(disabled, "No", "Entry")), 404)).isEqualTo(wrong);
        assertThat(ok(joinRaw(user, adultJoin(held, "No", "Entry")), 404)).isEqualTo(wrong);
        assertThat(jdbc.queryForObject("select count(*) from course_join where account_id = ?::uuid", Integer.class, user.accountId())).isZero();
        assertThat(errorCode(call(user, "POST", myJoins(user) + "/lookup", Map.of("code", "")), 400)).isEqualTo("VALIDATION_FAILED");
    }

    // ---------------------------------------------------------------- joining

    @Test
    void joiningCreatesAPendingJoinTheKurumSeesAndGivesNoAccess() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String body = ok(joinRaw(user, childJoin(code, "Ece", "Yilmaz")), 201);
        String joinId = read(body, "$.id");
        assertThat(read(body, "$.status")).isEqualTo("PENDING");
        assertThat(read(body, "$.courseId")).isEqualTo(course);
        assertThat(read(body, "$.studentFirstName")).isEqualTo("Ece");
        assertThat(read(body, "$.expiresAt")).isNotEqualTo("null");

        // The user's list ("Onay bekleniyor"), newest first, with the filter.
        String second = join(user, childJoin(code, "Mert", "Kaya"));
        String mine = ok(call(user, "GET", myJoins(user), null), 200);
        assertThat(JsonPath.<List<String>>read(mine, "$.items[*].id")).containsExactly(second, joinId);
        assertThat(JsonPath.<Integer>read(ok(call(user, "GET", myJoins(user) + "?status=PENDING", null), 200), "$.totalElements")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(ok(call(user, "GET", myJoins(user) + "?status=ACCEPTED", null), 200), "$.totalElements")).isZero();

        // Nothing is created before an answer: no student, no enrolment, no course space.
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();
        assertThat(openEnrolments(course)).isZero();
        assertThat(ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/courses/" + course + "/announcements", null), 404)).contains("COURSE_NOT_FOUND");

        // The managers (owner and staff) are told, in the app; the user gets nothing yet.
        assertThat(notifications(org.owner().accountId(), "NEW_APPLICATION")).isEqualTo(2);
        assertThat(notifications(org.staff().accountId(), "NEW_APPLICATION")).isEqualTo(2);
        assertThat(notifications(user.accountId(), "APPLICATION_STATUS")).isZero();
        String payload = jdbc.queryForObject("select payload::text from notification where account_id = ?::uuid and type = 'NEW_APPLICATION' limit 1", String.class,
                org.owner().accountId());
        assertThat(payload).contains("COURSE_JOIN").contains("joinId").doesNotContain("Ece").doesNotContain("Yilmaz");

        // The kurum list: who asked, the student entered, the guardian, newest first; the count for the badge.
        String list = ok(call(org.staff(), "GET", providerJoins(org), null), 200);
        assertThat(JsonPath.<List<String>>read(list, "$.items[*].id")).containsExactly(second, joinId);
        assertThat(read(list, "$.items[1].requesterName")).isEqualTo("Test Person");
        assertThat(read(list, "$.items[1].studentLastName")).isEqualTo("Yilmaz");
        assertThat(read(list, "$.items[1].studentAge")).isEqualTo("10");
        assertThat(read(list, "$.items[1].guardian.phone")).isEqualTo("+905321234567");
        assertThat(read(ok(call(org.owner(), "GET", providerJoins(org) + "/count", null), 200), "$.pending")).isEqualTo("2");
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_SUBMITTED");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid", String.class, org.providerId());
        assertThat(log).doesNotContain("Yilmaz").doesNotContain("5321234567");
    }

    @Test
    void theFormRulesAreTheApplicationRulesAndAdultsAndMinorsDiffer() throws Exception {
        Org org = org();
        String child = course(org, "SPORTS", null);
        String code = enableCode(org, child);
        Login user = plainUser();

        Map<String, Object> noGuardian = childJoin(code, "Kid", "One");
        noGuardian.remove("guardian");
        assertThat(errorCode(joinRaw(user, noGuardian), 400)).isEqualTo("GUARDIAN_REQUIRED");
        Map<String, Object> noConsent = childJoin(code, "Kid", "Two");
        joinConsents(noConsent).put("guardianConsent", false);
        assertThat(errorCode(joinRaw(user, noConsent), 400)).isEqualTo("GUARDIAN_CONSENT_REQUIRED");
        Map<String, Object> noVersion = childJoin(code, "Kid", "Three");
        joinConsents(noVersion).remove("guardianVersion");
        assertThat(errorCode(joinRaw(user, noVersion), 400)).isEqualTo("VERSION_REQUIRED");
        Map<String, Object> oldPrivacy = childJoin(code, "Kid", "Four");
        joinConsents(oldPrivacy).put("privacyNoticeVersion", "2020-01-01");
        assertThat(errorCode(joinRaw(user, oldPrivacy), 400)).isEqualTo("LEGAL_VERSION_OUTDATED");
        Map<String, Object> oldGuardian = childJoin(code, "Kid", "Five");
        joinConsents(oldGuardian).put("guardianVersion", "2020-01-01");
        assertThat(errorCode(joinRaw(user, oldGuardian), 400)).isEqualTo("LEGAL_VERSION_OUTDATED");
        Map<String, Object> tooOld = adultJoin(code, "Too", "Old"); // 30 in a course for 8 to 12 year olds
        assertThat(errorCode(joinRaw(user, tooOld), 400)).isEqualTo("AGE_OUT_OF_RANGE");
        Map<String, Object> future = childJoin(code, "Future", "Kid");
        student(future).put("birthDate", java.time.LocalDate.now().plusDays(3).toString());
        assertThat(errorCode(joinRaw(user, future), 400)).isEqualTo("INVALID_BIRTH_DATE");
        Map<String, Object> withGrade = childJoin(code, "Grade", "Kid");
        student(withGrade).put("grade", 5);
        assertThat(errorCode(joinRaw(user, withGrade), 400)).isEqualTo("GRADE_EDUCATION_ONLY");
        Map<String, Object> status = childJoin(code, "Sneaky", "Kid");
        status.put("status", "ACCEPTED");
        assertThat(errorCode(joinRaw(user, status), 400)).isEqualTo("INVALID_REQUEST");
        Map<String, Object> noPrivacy = childJoin(code, "Nopriv", "Kid");
        noPrivacy.put("consents", Map.of("guardianConsent", true));
        assertThat(errorCode(joinRaw(user, noPrivacy), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(jdbc.queryForObject("select count(*) from course_join where account_id = ?::uuid", Integer.class, user.accountId())).isZero();

        // An adult needs no guardian and may not send one.
        String adultCode = enableCode(org, adultCourse(org));
        Map<String, Object> withGuardian = childJoin(adultCode, "Adult", "Person");
        student(withGuardian).put("birthDate", birthYearsAgo(30));
        assertThat(errorCode(joinRaw(user, withGuardian), 400)).isEqualTo("GUARDIAN_NOT_ALLOWED");
        String saved = ok(joinRaw(user, adultJoin(adultCode, "Adult", "Person")), 201);
        assertThat(read(saved, "$.status")).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select guardian_first_name from course_join where id = ?::uuid", String.class, read(saved, "$.id"))).isNull();
        assertThat(jdbc.queryForObject("select privacy_notice_version from course_join where id = ?::uuid", String.class, read(saved, "$.id")))
                .isEqualTo(privacyVersion());
    }

    @Test
    void genderRuleOfASportsCourseAndTheGradeOfAnEducationCourseAreHardBlocks() throws Exception {
        Org org = org();
        Login user = plainUser();
        String girls = enableCode(org, course(org, "SPORTS", b -> b.put("gender", "FEMALE")));
        Map<String, Object> noGender = childJoin(girls, "No", "Gender");
        student(noGender).remove("gender");
        assertThat(errorCode(joinRaw(user, noGender), 400)).isEqualTo("GENDER_REQUIRED");
        Map<String, Object> boy = childJoin(girls, "Some", "Boy");
        student(boy).put("gender", "MALE");
        assertThat(errorCode(joinRaw(user, boy), 400)).isEqualTo("GENDER_MISMATCH");
        join(user, childJoin(girls, "Some", "Girl"));

        // A course without a gender rule does not ask for the gender.
        String open = enableCode(org, course(org, "SPORTS", null));
        Map<String, Object> free = childJoin(open, "Any", "Child");
        student(free).remove("gender");
        join(user, free);

        String edu = enableCode(org, course(org, "EDUCATION", null)); // grades 9 to 12
        Map<String, Object> noGrade = childJoin(edu, "No", "Grade");
        student(noGrade).put("birthDate", birthYearsAgo(16));
        assertThat(errorCode(joinRaw(user, noGrade), 400)).isEqualTo("GRADE_REQUIRED");
        Map<String, Object> low = childJoin(edu, "Low", "Grade");
        student(low).put("birthDate", birthYearsAgo(16));
        student(low).put("grade", 5);
        assertThat(errorCode(joinRaw(user, low), 400)).isEqualTo("GRADE_OUT_OF_RANGE");
        Map<String, Object> fit = childJoin(edu, "Fit", "Grade");
        student(fit).put("birthDate", birthYearsAgo(16));
        student(fit).put("grade", 10); // the age is not checked for education
        assertThat(read(ok(joinRaw(user, fit), 201), "$.status")).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select student_grade from course_join where student_first_name = 'Fit'", Short.class)).isEqualTo((short) 10);
    }

    @Test
    void oneOpenJoinPerStudentAndNobodyJoinsACourseTheyAreAlreadyIn() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String first = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(errorCode(joinRaw(user, childJoin(code, "ECE", "yilmaz")), 409)).isEqualTo("DUPLICATE_JOIN"); // case ignored
        join(user, childJoin(code, "Ece", "Other")); // another child is fine
        Login other = plainUser();
        join(other, childJoin(code, "Ece", "Yilmaz")); // another account is fine

        // After a withdrawal the same student may join again.
        ok(call(user, "POST", myJoins(user) + "/" + first + "/withdraw", null), 200);
        String again = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(again).isNotEqualTo(first);

        // Already in the course (open enrolment of a student linked to this account).
        accept(org.owner(), org, again, null);
        assertThat(errorCode(joinRaw(user, childJoin(code, "Ece", "Yilmaz")), 409)).isEqualTo("ALREADY_ENROLLED");

        // An open application of the same person.
        Login applicant = plainUser();
        submit(applicant, childBody(course, "Ada", "Demir"));
        assertThat(errorCode(joinRaw(applicant, childJoin(code, "Ada", "Demir")), 409)).isEqualTo("ALREADY_APPLIED");
    }

    @Test
    void withdrawOnlyWhilePendingAndOnlyByTheAccount() throws Exception {
        Org org = org();
        String code = enableCode(org, course(org, "SPORTS", null));
        Login user = plainUser();
        Login stranger = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(errorCode(call(stranger, "POST", myJoins(stranger) + "/" + id + "/withdraw", null), 404)).isEqualTo("JOIN_NOT_FOUND");
        assertThat(errorCode(call(stranger, "GET", myJoins(stranger) + "/" + id, null), 404)).isEqualTo("JOIN_NOT_FOUND");
        assertThat(read(ok(call(user, "POST", myJoins(user) + "/" + id + "/withdraw", null), 200), "$.status")).isEqualTo("WITHDRAWN");
        assertThat(errorCode(call(user, "POST", myJoins(user) + "/" + id + "/withdraw", null), 409)).isEqualTo("JOIN_NOT_PENDING");
        // The kurum can no longer answer it, and the badge is back to zero.
        assertThat(act(org, id, "accept", null).code(409)).isEqualTo("JOIN_NOT_PENDING");
        assertThat(act(org, id, "reject", null).code(409)).isEqualTo("JOIN_NOT_PENDING");
        assertThat(read(ok(call(org.owner(), "GET", providerJoins(org) + "/count", null), 200), "$.pending")).isEqualTo("0");
        assertThat(notifications(org.owner().accountId(), "APPLICATION_STATUS")).isEqualTo(1); // "withdrawn"
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_WITHDRAWN");
        // An accepted join cannot be withdrawn (the user leaves through the course, later).
        String id2 = join(user, childJoin(code, "Mert", "Kaya"));
        accept(org.owner(), org, id2, null);
        assertThat(errorCode(call(user, "POST", myJoins(user) + "/" + id2 + "/withdraw", null), 409)).isEqualTo("JOIN_NOT_PENDING");
    }

    // ---------------------------------------------------------------- accept

    @Test
    void acceptingWithoutAStudentCreatesAJoinCodeStudentWithAnEnrolment() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));

        String accepted = accept(org.staff(), org, id, null);
        assertThat(read(accepted, "$.status")).isEqualTo("ACCEPTED");
        String studentId = read(accepted, "$.studentId");
        String student = studentJson(org, studentId);
        assertThat(read(student, "$.source")).isEqualTo("JOIN_CODE");
        assertThat(read(student, "$.appliedViaApp")).isEqualTo("false"); // Q-L
        assertThat(read(student, "$.linkedToAccount")).isEqualTo("true");
        assertThat(read(student, "$.status")).isEqualTo("ACTIVE");
        assertThat(read(student, "$.guardianFirstName")).isEqualTo("Guardian");
        assertThat(read(student, "$.guardianPhone")).isEqualTo("+905321234567");
        assertThat(read(student, "$.enrolments[0].source")).isEqualTo("JOIN_CODE");
        assertThat(read(student, "$.enrolments[0].open")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select linked_account_id::text from student where id = ?::uuid", String.class, studentId)).isEqualTo(user.accountId());
        assertThat(openEnrolments(course)).isEqualTo(1);
        assertThat(joinStatus(user, id)).isEqualTo("ACCEPTED");
        assertThat(notifications(user.accountId(), "APPLICATION_STATUS")).isEqualTo(1);
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_ACCEPTED", "STUDENT_CREATED", "STUDENT_ENROLLED");

        // Two members cannot accept the same join twice; the badge is empty.
        assertThat(act(org, id, "accept", null).code(409)).isEqualTo("JOIN_NOT_PENDING");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(read(ok(call(org.owner(), "GET", providerJoins(org) + "/count", null), 200), "$.pending")).isEqualTo("0");

        // The same child joining a second course of the kurum is the same student (no second record).
        String c2 = course(org, "SPORTS", null);
        String id2 = join(user, childJoin(enableCode(org, c2), "ECE", "Yilmaz"));
        assertThat(read(accept(org.owner(), org, id2, null), "$.studentId")).isEqualTo(studentId);
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        assertThat(openEnrolments(c2)).isEqualTo(1);
    }

    @Test
    void theSuggestedMatchesAreNameAndBirthDateOrGuardianPhoneAndAcceptingWithAStudentLinksIt() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        String same = handStudent(org, "Ece", "Yılmaz", 10, "0533 000 11 22"); // same person, Turkish letters folded
        String phone = handStudent(org, "Different", "Name", 11, "0532 123 45 67"); // same guardian phone as the join
        handStudent(org, "Nobody", "Alike", 12, "0544 999 88 77");
        Login user = plainUser();
        String id = join(user, childJoin(code, "ECE", "YILMAZ"));

        String detail = ok(call(org.owner(), "GET", providerJoins(org) + "/" + id, null), 200);
        assertThat(JsonPath.<List<String>>read(detail, "$.suggestedMatches[*].studentId")).containsExactlyInAnyOrder(same, phone);
        assertThat(JsonPath.<List<String>>read(detail, "$.suggestedMatches[?(@.studentId=='" + same + "')].matchedBy[*]")).containsExactly("NAME_AND_BIRTH_DATE");
        assertThat(JsonPath.<List<String>>read(detail, "$.suggestedMatches[?(@.studentId=='" + phone + "')].matchedBy[*]")).containsExactly("GUARDIAN_PHONE");
        assertThat(JsonPath.<List<Boolean>>read(detail, "$.suggestedMatches[*].matchable")).containsOnly(true);
        // The list rows carry them too.
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org) + "?status=PENDING", null), 200),
                "$.items[0].suggestedMatches[*].studentId")).containsExactlyInAnyOrder(same, phone);

        String accepted = accept(org.owner(), org, id, same);
        assertThat(read(accepted, "$.studentId")).isEqualTo(same);
        String student = studentJson(org, same);
        assertThat(read(student, "$.source")).isEqualTo("MANUAL"); // unchanged
        assertThat(read(student, "$.appliedViaApp")).isEqualTo("false");
        assertThat(read(student, "$.linkedToAccount")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select linked_account_id::text from student where id = ?::uuid", String.class, same)).isEqualTo(user.accountId());
        assertThat(read(student, "$.enrolments[0].source")).isEqualTo("JOIN_CODE");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(3); // none created
        // An accepted join shows no suggestions any more.
        assertThat(JsonPath.<List<?>>read(ok(call(org.owner(), "GET", providerJoins(org) + "/" + id, null), 200), "$.suggestedMatches")).isEmpty();
    }

    @Test
    void aStudentLinkedToAnotherAccountCannotBeMatchedAndForeignOrPassiveStudentsAreRefused() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login owner = plainUser();
        Login user = plainUser();
        String linked = handStudent(org, "Ece", "Yilmaz", 10, "0533 000 11 22");
        jdbc.update("update student set linked_account_id = ?::uuid where id = ?::uuid", owner.accountId(), linked); // one account per student (Q-N)
        String foreign = handStudent(other, "Ece", "Yilmaz", 10, "0533 000 11 22");
        String passive = handStudent(org, "Passive", "Child", 10, "0532 123 45 67");
        ok(call(org.owner(), "POST", "/api/v1/providers/" + org.providerId() + "/students/" + passive + "/status", Map.of("status", "PASSIVE")), 200);
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));

        String detail = ok(call(org.owner(), "GET", providerJoins(org) + "/" + id, null), 200);
        assertThat(JsonPath.<List<Boolean>>read(detail, "$.suggestedMatches[?(@.studentId=='" + linked + "')].matchable")).containsExactly(false);
        assertThat(JsonPath.<List<Boolean>>read(detail, "$.suggestedMatches[?(@.studentId=='" + passive + "')].matchable")).containsExactly(false);
        assertThat(JsonPath.<List<String>>read(detail, "$.suggestedMatches[*].studentId")).doesNotContain(foreign);

        assertThat(act(org, id, "accept", Map.of("studentId", linked)).code(409)).isEqualTo("STUDENT_LINKED_TO_OTHER_ACCOUNT");
        assertThat(act(org, id, "accept", Map.of("studentId", foreign)).code(404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(act(org, id, "accept", Map.of("studentId", passive)).code(409)).isEqualTo("STUDENT_PASSIVE");
        assertThat(act(org, id, "accept", Map.of("studentId", UUID.randomUUID().toString())).code(404)).isEqualTo("STUDENT_NOT_FOUND");
        // Nothing changed: still pending, the other account's link is intact, no enrolment.
        assertThat(joinStatus(user, id)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select linked_account_id::text from student where id = ?::uuid", String.class, linked)).isEqualTo(owner.accountId());
        assertThat(openEnrolments(course)).isZero();
        // The kurum can still add a new student for it.
        assertThat(read(accept(org.owner(), org, id, null), "$.status")).isEqualTo("ACCEPTED");
    }

    @Test
    void capacityCountsAndAFullCourseLeavesTheJoinPending() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", b -> b.put("capacity", 1));
        String code = enableCode(org, course);
        Login a = plainUser();
        Login b = plainUser();
        String ja = join(a, childJoin(code, "First", "Child"));
        String jb = join(b, childJoin(code, "Second", "Child"));
        accept(org.owner(), org, ja, null);
        assertThat(act(org, jb, "accept", null).code(409)).isEqualTo("COURSE_FULL");
        assertThat(joinStatus(b, jb)).isEqualTo("PENDING");
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1); // rolled back
        assertThat(openEnrolments(course)).isEqualTo(1);
        // Room opens when the first student leaves.
        jdbc.update("update course_enrolment set end_date = start_date where course_id = ?::uuid", course);
        assertThat(read(accept(org.owner(), org, jb, null), "$.status")).isEqualTo("ACCEPTED");
        assertThat(openEnrolments(course)).isEqualTo(1);
    }

    @Test
    void anArchivedCourseTakesNoNewStudentsThroughAJoin() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        String id = join(user, childJoin(enableCode(org, course), "Late", "Child"));
        courseAction(org.owner(), org.providerId(), course, "archive", 200);
        assertThat(act(org, id, "accept", null).code(409)).isEqualTo("COURSE_ARCHIVED");
    }

    // ---------------------------------------------------------------- reject

    @Test
    void rejectingShowsTheReasonToTheUserAndCreatesNothing() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(errorCode(call(org.staff(), "POST", providerJoins(org) + "/" + id + "/reject", Map.of("reason", "x".repeat(501))), 400)).isEqualTo("VALIDATION_FAILED");
        String rejected = ok(call(org.staff(), "POST", providerJoins(org) + "/" + id + "/reject", Map.of("reason", "  Group is for beginners  ")), 200);
        assertThat(read(rejected, "$.status")).isEqualTo("REJECTED");
        String mine = ok(call(user, "GET", myJoins(user) + "/" + id, null), 200);
        assertThat(read(mine, "$.status")).isEqualTo("REJECTED");
        assertThat(read(mine, "$.rejectReason")).isEqualTo("Group is for beginners");
        assertThat(notifications(user.accountId(), "APPLICATION_STATUS")).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();
        assertThat(act(org, id, "reject", null).code(409)).isEqualTo("JOIN_NOT_PENDING");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid", String.class, org.providerId());
        assertThat(log).doesNotContain("beginners");
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_REJECTED");
        // The body may be left out; and the same student may ask again.
        String again = join(user, childJoin(code, "Ece", "Yilmaz"));
        assertThat(JsonPath.<Object>read(ok(call(org.owner(), "POST", providerJoins(org) + "/" + again + "/reject", null), 200), "$.rejectReason")).isNull();
    }

    // ---------------------------------------------------------------- expiry

    @Test
    void unansweredJoinsExpireAfterThirtyDaysAndTheUserIsTold() throws Exception {
        Org org = org();
        String code = enableCode(org, course(org, "SPORTS", null));
        Login user = plainUser();
        String old = join(user, childJoin(code, "Old", "Join"));
        String fresh = join(user, childJoin(code, "Fresh", "Join"));
        jdbc.update("update course_join set created_at = now() - interval '31 days' where id = ?::uuid", old);

        // Before the job: the overdue one is already out of the badge and the pending list, and cannot be accepted.
        assertThat(read(ok(call(org.owner(), "GET", providerJoins(org) + "/count", null), 200), "$.pending")).isEqualTo("1");
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org) + "?status=PENDING", null), 200), "$.items[*].id")).containsExactly(fresh);
        assertThat(act(org, old, "accept", null).code(409)).isEqualTo("JOIN_NOT_PENDING");

        assertThat(expiry.expireDue(Instant.now())).isEqualTo(1);
        assertThat(expiry.expireDue(Instant.now())).isZero();
        assertThat(joinStatus(user, old)).isEqualTo("EXPIRED");
        assertThat(joinStatus(user, fresh)).isEqualTo("PENDING");
        assertThat(notifications(user.accountId(), "APPLICATION_STATUS")).isEqualTo(1);
        assertThat(actions(org.providerId())).contains("COURSE_JOIN_EXPIRED");
        assertThat(JsonPath.<Object>read(ok(call(user, "GET", myJoins(user) + "/" + old, null), 200), "$.expiresAt")).isNull();
        // An expired join can be asked again.
        join(user, childJoin(code, "Old", "Join"));
    }

    @Test
    void oldEndedJoinsAreDeletedAfterTwoYearsButAcceptedOnesStay() throws Exception {
        Org org = org();
        String code = enableCode(org, course(org, "SPORTS", null));
        Login user = plainUser();
        String rejected = join(user, childJoin(code, "Rej", "Ected"));
        ok(call(org.owner(), "POST", providerJoins(org) + "/" + rejected + "/reject", null), 200);
        String accepted = join(user, childJoin(code, "Acc", "Epted"));
        accept(org.owner(), org, accepted, null);
        String recent = join(user, childJoin(code, "Rec", "Ent"));
        ok(call(user, "POST", myJoins(user) + "/" + recent + "/withdraw", null), 200);
        jdbc.update("update course_join set updated_at = now() - interval '3 years' where id in (?::uuid, ?::uuid)", rejected, accepted);
        assertThat(expiry.deleteOldEnded(Instant.now())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from course_join where account_id = ?::uuid", Integer.class, user.accountId())).isEqualTo(2);
        assertThat(joinStatus(user, accepted)).isEqualTo("ACCEPTED");
    }

    // ---------------------------------------------------------------- lists

    @Test
    void theKurumListFiltersByCourseAndStatusAndPages() throws Exception {
        Org org = org();
        String c1 = course(org, "SPORTS", null);
        String c2 = course(org, "SPORTS", null);
        String code1 = enableCode(org, c1);
        String code2 = enableCode(org, c2);
        Login user = plainUser();
        String a = join(user, childJoin(code1, "Aa", "One"));
        String b = join(user, childJoin(code1, "Bb", "Two"));
        String c = join(user, childJoin(code2, "Cc", "Three"));
        ok(call(org.owner(), "POST", providerJoins(org) + "/" + b + "/reject", null), 200);

        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org), null), 200), "$.items[*].id")).containsExactly(c, b, a);
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org) + "?courseId=" + c1, null), 200), "$.items[*].id")).containsExactly(b, a);
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org) + "?courseId=" + c1 + "&status=PENDING", null), 200), "$.items[*].id"))
                .containsExactly(a);
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", providerJoins(org) + "?status=REJECTED", null), 200), "$.items[*].id")).containsExactly(b);
        String page = ok(call(org.owner(), "GET", providerJoins(org) + "?size=2&page=1", null), 200);
        assertThat(JsonPath.<List<String>>read(page, "$.items[*].id")).containsExactly(a);
        assertThat(read(page, "$.totalElements")).isEqualTo("3");
        assertThat(errorCode(call(org.owner(), "GET", providerJoins(org) + "?courseId=" + UUID.randomUUID(), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(errorCode(call(org.owner(), "GET", providerJoins(org) + "?status=NOPE", null), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(read(ok(call(org.staff(), "GET", providerJoins(org) + "/count", null), 200), "$.pending")).isEqualTo("2");
    }

    // ---------------------------------------------------------------- privacy

    @Test
    void downloadMyDataHoldsTheJoinsAndDeletingTheAccountOrTheCourseDeletesThem() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String code = enableCode(org, course);
        Login user = plainUser();
        String id = join(user, childJoin(code, "Ece", "Yilmaz"));
        String export = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/data-export", null), 200);
        assertThat(JsonPath.<List<?>>read(export, "$.courseJoins")).hasSize(1);
        assertThat(read(export, "$.courseJoins[0].id")).isEqualTo(id);
        assertThat(read(export, "$.courseJoins[0].status")).isEqualTo("PENDING");
        assertThat(read(export, "$.courseJoins[0].studentFirstName")).isEqualTo("Ece");
        assertThat(read(export, "$.courseJoins[0].guardian.firstName")).isEqualTo("Guardian");
        assertThat(read(export, "$.courseJoins[0].courseId")).isEqualTo(course);

        // Deleting the account deletes its joins (database cascade).
        jdbc.update("delete from account where id = ?::uuid", user.accountId());
        assertThat(jdbc.queryForObject("select count(*) from course_join where id = ?::uuid", Integer.class, id)).isZero();

        // Deleting the course takes its pending joins and its code with it.
        Login second = plainUser();
        String id2 = join(second, childJoin(code, "Mert", "Kaya"));
        ok(call(org.owner(), "DELETE", "/api/v1/providers/" + org.providerId() + "/courses/" + course, null), 204);
        assertThat(jdbc.queryForObject("select count(*) from course_join where id = ?::uuid", Integer.class, id2)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from course_join_code where code = ?", Integer.class, code)).isZero();
    }
}
