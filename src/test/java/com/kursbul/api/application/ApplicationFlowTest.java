package com.kursbul.api.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.mail.ApplicationNoticeEmail;
import com.kursbul.api.mail.ApplicationNoticeEmail.Kind;
import com.kursbul.api.mail.EmailTemplates;
import com.kursbul.api.support.ApplicationTestBase;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Applications (API step 6, doc 19): the happy paths for the simple flow, sports with tryouts and Eğitim with a grade;
 * every rule of the form; duplicates (also Turkish letters); the daily limit; every legal and illegal status change;
 * optimistic locking; what each side sees; emails; and cleanup when a provider or an account is deleted.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ApplicationFlowTest extends ApplicationTestBase {

    private Org org;
    private String art;
    private String sportsTryout;
    private String sportsWarn;
    private String sportsMale;
    private String edu;
    private String eduAll;
    private String draftCourse;
    private String archivedCourse;
    private String closedCourse;
    private String inactiveCourse;

    @BeforeEach
    void fixture() throws Exception {
        if (org != null) {
            return;
        }
        Org o = org();
        art = course(o, "ART", null);
        sportsTryout = course(o, "SPORTS", b -> b.put("tryoutRequired", true));
        sportsWarn = course(o, "SPORTS", b -> b.put("healthWarnings", "Not for people with asthma."));
        sportsMale = course(o, "SPORTS", b -> b.put("gender", "MALE"));
        edu = course(o, "EDUCATION", null);
        eduAll = course(o, "EDUCATION", b -> {
            b.remove("gradeMin");
            b.remove("gradeMax");
            b.put("allGradeLevels", true);
        });
        draftCourse = draft(o.owner(), o.providerId(), courseBody("ART", "Taslak " + newTag()));
        archivedCourse = course(o, "ART", null);
        courseAction(o.owner(), o.providerId(), archivedCourse, "archive", 200);
        closedCourse = course(o, "ART", null);
        int version = Integer.parseInt(read(getAs(o.owner(), "/api/v1/providers/" + o.providerId() + "/courses/" + closedCourse), "$.version"));
        MvcResult off = mvc.perform(authed(putJson("/api/v1/providers/" + o.providerId() + "/courses/" + closedCourse + "/accepting-applications",
                "{\"accepting\":false,\"version\":" + version + "}"), o.owner().token())).andReturn();
        assertThat(off.getResponse().getStatus()).isEqualTo(200);
        Org inactive = org();
        inactiveCourse = course(inactive, "ART", null);
        jdbc.update("update provider set active = false where id = ?::uuid", inactive.providerId());
        org = o;
    }

    private String getAs(Login who, String url) throws Exception {
        MvcResult r = mvc.perform(authed(get(url), who.token())).andReturn();
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private int statusOf(Login who, String url) throws Exception {
        return mvc.perform(authed(get(url), who.token())).andReturn().getResponse().getStatus();
    }

    private static String name(int i) {
        return "Ad" + (char) ('a' + i);
    }

    // ---------------------------------------------------------------- happy paths

    @Test
    void simpleFlowForAnArtCourse() throws Exception {
        Login parent = plainUser();
        String json = submit(parent, childBody(art, "Elif", "Demir"));
        String id = applicationId(json);
        assertThat(read(json, "$.status")).isEqualTo("SUBMITTED");
        assertThat(read(json, "$.version")).isEqualTo("0");
        assertThat(read(json, "$.courseId")).isEqualTo(art);
        assertThat(read(json, "$.providerName")).startsWith("Club ");
        assertThat(read(json, "$.applicant.age")).isEqualTo("10");
        assertThat(read(json, "$.guardian.relationship")).isEqualTo("MOTHER");
        assertThat(read(json, "$.guardian.phone")).isEqualTo("+905321234567");
        assertThat(json).doesNotContain(parent.email()).doesNotContain(parent.accountId());
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid order by consent_type", String.class, id))
                .containsExactly("GUARDIAN_FOR_MINOR", "PRIVACY_NOTICE");
        assertThat(jdbc.queryForObject("select count(distinct text_version) from consent_record where application_id = ?::uuid", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from application_health where application_id = ?::uuid", Integer.class, id)).isZero();

        // Emails: confirmation to the applicant, "new application" to both managers; in-app rows for all three.
        assertThat(mail.noticeCount(parent.email(), Kind.SUBMITTED)).isEqualTo(1);
        assertThat(mail.noticeCount(org.owner().email(), Kind.NEW_APPLICATION)).isGreaterThanOrEqualTo(1);
        assertThat(mail.noticeCount(org.staff().email(), Kind.NEW_APPLICATION)).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = 'APPLICATION_STATUS'", Integer.class, parent.accountId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and type = 'NEW_APPLICATION' and payload->>'applicationId' = ?",
                Integer.class, org.owner().accountId(), id)).isEqualTo(1);

        // The provider sees it in the inbox, with the full form in the detail view, but no account data.
        String list = getAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/applications?courseId=" + art + "&status=SUBMITTED");
        assertThat(list).contains(id).doesNotContain(parent.email()).doesNotContain(parent.accountId());
        String detail = getAs(org.owner(), providerBase(org) + id);
        assertThat(read(detail, "$.applicant.firstName")).isEqualTo("Elif");
        assertThat(read(detail, "$.guardian.lastName")).isEqualTo("Parent");
        assertThat(detail).doesNotContain(parent.email()).doesNotContain(parent.accountId());
        assertThat(jdbc.queryForObject("select first_response_at is null from application where id = ?::uuid", Boolean.class, id)).isTrue();

        act(org.owner(), org, id, "review");
        assertThat(jdbc.queryForObject("select first_response_at is not null from application where id = ?::uuid", Boolean.class, id)).isTrue();
        String accepted = act(org.staff(), org, id, "accept");
        assertThat(read(accepted, "$.status")).isEqualTo("ACCEPTED");
        assertThat(jdbc.queryForObject("select final_status_at is null from application where id = ?::uuid", Boolean.class, id)).isTrue();
        assertThat(mail.noticeCount(parent.email(), Kind.IN_REVIEW)).isEqualTo(1);
        assertThat(mail.noticeCount(parent.email(), Kind.ACCEPTED)).isEqualTo(1);

        // Kurslarım
        String mine = getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/courses");
        assertThat(read(mine, "$.totalElements")).isEqualTo("1");
        assertThat(read(mine, "$.items[0].courseId")).isEqualTo(art);
        assertThat(read(mine, "$.items[0].applicationId")).isEqualTo(id);

        MvcResult left = applicantPost(parent, id, "leave");
        assertThat(left.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(left.getResponse().getContentAsString(), "$.status")).isEqualTo("LEFT");
        assertThat(jdbc.queryForObject("select final_status_at is not null from application where id = ?::uuid", Boolean.class, id)).isTrue();
        assertThat(read(getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/courses"), "$.totalElements")).isEqualTo("0");
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and payload->>'status' = 'LEFT'", Integer.class,
                org.owner().accountId())).isGreaterThanOrEqualTo(1);

        // Applying again is allowed once the earlier one has ended.
        submit(parent, childBody(art, "Elif", "Demir"));
    }

    @Test
    void sportsFlowWithTryoutAndHealthData() throws Exception {
        Login parent = plainUser();
        String support = "Uses a hearing aid in the left ear";
        String json = submit(parent, sportsChildBody(sportsTryout, "Can", "Yilmaz", true, support));
        String id = applicationId(json);
        assertThat(read(json, "$.health.heightCm")).isEqualTo("140");
        assertThat(read(json, "$.health.supportNeedsText")).isEqualTo(support);
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid order by consent_type", String.class, id))
                .containsExactly("GUARDIAN_FOR_MINOR", "HEALTH_DATA", "PRIVACY_NOTICE");

        // Encrypted at rest.
        String stored = jdbc.queryForObject("select support_needs_text from application_health where application_id = ?::uuid", String.class, id);
        assertThat(stored).startsWith("v1:").doesNotContain("hearing");

        // The provider sees it decrypted in the detail view only, never in lists.
        String detail = getAs(org.owner(), providerBase(org) + id);
        assertThat(read(detail, "$.health.supportNeedsText")).isEqualTo(support);
        assertThat(read(detail, "$.health.weightKg")).isEqualTo("35.5");
        String list = getAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + sportsTryout + "/applications");
        assertThat(list).contains(id).doesNotContain("hearing").doesNotContain("heightCm").doesNotContain("health");

        // A tryout course: nobody skips the tryout.
        assertThat(actExpect(org.owner(), org, id, "accept", 409)).isEqualTo("INVALID_STATUS_TRANSITION");
        act(org.owner(), org, id, "review");
        assertThat(actExpect(org.owner(), org, id, "accept", 409)).isEqualTo("INVALID_STATUS_TRANSITION");

        // Invitation: date and place are required, the date must be in the future.
        MvcResult noPlace = act(org.owner(), org, id, "tryout-invitation", "{\"version\":" + versionOf(org.owner(), org, id) + ",\"tryoutAt\":\""
                + Instant.now().plus(Duration.ofDays(3)) + "\"}");
        assertThat(noPlace.getResponse().getStatus()).isEqualTo(400);
        MvcResult past = act(org.owner(), org, id, "tryout-invitation", "{\"version\":" + versionOf(org.owner(), org, id)
                + ",\"tryoutAt\":\"2020-01-01T10:00:00Z\",\"tryoutPlace\":\"Hall\"}");
        assertThat(read(past.getResponse().getContentAsString(), "$.code")).isEqualTo("TRYOUT_DATE_IN_PAST");
        MvcResult invited = act(org.owner(), org, id, "tryout-invitation", tryoutBody(versionOf(org.owner(), org, id), "Kadikoy Spor Salonu"));
        assertThat(invited.getResponse().getStatus()).as(invited.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(read(invited.getResponse().getContentAsString(), "$.status")).isEqualTo("TRYOUT_PENDING");
        ApplicationNoticeEmail tryoutMail = mail.notices(parent.email()).stream().filter(n -> n.kind() == Kind.TRYOUT_INVITE).findFirst().orElseThrow();
        assertThat(tryoutMail.tryoutPlace()).isEqualTo("Kadikoy Spor Salonu");
        assertThat(EmailTemplates.applicationBody(tryoutMail)).contains("Kadikoy Spor Salonu");
        // Another invitation from TRYOUT_PENDING is not a legal move.
        assertThat(act(org.owner(), org, id, "tryout-invitation", tryoutBody(versionOf(org.owner(), org, id), "Elsewhere")).getResponse().getStatus()).isEqualTo(409);

        // The applicant sees the tryout details only while TRYOUT_PENDING, and never in the list.
        String own = applicantGet(parent, id);
        assertThat(read(own, "$.tryout.place")).isEqualTo("Kadikoy Spor Salonu");
        assertThat(read(own, "$.tryout.notes")).isEqualTo("Bring sports shoes");
        assertThat(getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/applications")).doesNotContain("Kadikoy").doesNotContain("Bring sports");

        assertThat(read(act(org.owner(), org, id, "accept"), "$.status")).isEqualTo("ACCEPTED");
        assertThat(JsonPath.<Object>read(applicantGet(parent, id), "$.tryout")).isNull();
        // The provider keeps seeing what it entered.
        assertThat(read(getAs(org.owner(), providerBase(org) + id), "$.tryout.place")).isEqualTo("Kadikoy Spor Salonu");

        // Remove: ACCEPTED only, final.
        String removed = act(org.owner(), org, id, "remove");
        assertThat(read(removed, "$.status")).isEqualTo("REMOVED");
        assertThat(mail.noticeCount(parent.email(), Kind.REMOVED)).isEqualTo(1);
        assertThat(actExpect(org.owner(), org, id, "remove", 409)).isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(jdbc.queryForObject("select final_status_at is not null from application where id = ?::uuid", Boolean.class, id)).isTrue();
    }

    @Test
    void educationFlowWithAGrade() throws Exception {
        Login parent = plainUser();
        Map<String, Object> body = childBody(edu, "Deniz", "Kara");
        applicant(body).put("grade", 10);
        String json = submit(parent, body);
        assertThat(read(json, "$.applicant.grade")).isEqualTo("10");
        assertThat(read(json, "$.courseType")).isEqualTo("EDUCATION");
        // Eğitim ignores the age: a 10-year-old with grade 10 is fine, an adult too.
        Map<String, Object> adult = adultBody(edu, "Selin", "Aydin");
        applicant(adult).put("grade", 12);
        submit(parent, adult);

        Map<String, Object> missing = childBody(edu, "Mert", "Kara");
        assertThat(refused(parent, missing, 400)).isEqualTo("GRADE_REQUIRED");
        Map<String, Object> low = childBody(edu, "Mert", "Kara");
        applicant(low).put("grade", 5);
        assertThat(refused(parent, low, 400)).isEqualTo("GRADE_OUT_OF_RANGE");
        applicant(low).put("grade", 13);
        assertThat(refused(parent, low, 400)).isEqualTo("GRADE_OUT_OF_RANGE");
        applicant(low).put("grade", 14);
        assertThat(refused(parent, low, 400)).isEqualTo("VALIDATION_FAILED");
        applicant(low).put("grade", 0);
        assertThat(refused(parent, low, 400)).isEqualTo("VALIDATION_FAILED");

        // "All grade levels" accepts any grade, 1 to 13.
        for (int grade : new int[] {1, 13}) {
            Map<String, Object> any = adultBody(eduAll, name(grade), "Any");
            applicant(any).put("grade", grade);
            submit(parent, any);
        }
        // Grades are only for Eğitim.
        Map<String, Object> notEdu = childBody(art, "Ada", "Kara");
        applicant(notEdu).put("grade", 4);
        assertThat(refused(parent, notEdu, 400)).isEqualTo("GRADE_EDUCATION_ONLY");
    }

    // ---------------------------------------------------------------- the form

    @Test
    void ageRangeBlocksOnTheBoundaries() throws Exception {
        Login parent = plainUser();
        for (int age : new int[] {8, 12}) {
            Map<String, Object> ok = childBody(art, name(age), "Edge");
            applicant(ok).put("birthDate", birthYearsAgo(age));
            submit(parent, ok);
        }
        for (int age : new int[] {7, 13}) {
            Map<String, Object> no = childBody(art, name(age), "Edge");
            applicant(no).put("birthDate", birthYearsAgo(age));
            assertThat(refused(parent, no, 400)).isEqualTo("AGE_OUT_OF_RANGE");
        }
        assertThat(refused(parent, adultBody(art, "Old", "Person"), 400)).isEqualTo("AGE_OUT_OF_RANGE");
        Map<String, Object> future = childBody(art, "Time", "Traveller");
        applicant(future).put("birthDate", LocalDate.now().plusDays(2).toString());
        assertThat(refused(parent, future, 400)).isEqualTo("INVALID_BIRTH_DATE");
    }

    @Test
    void genderBlocksOnlyOnGenderSpecificSportsCourses() throws Exception {
        Login parent = plainUser();
        Map<String, Object> girl = sportsChildBody(sportsMale, "Gul", "Ak", false, null);
        assertThat(refused(parent, girl, 400)).isEqualTo("GENDER_MISMATCH");
        Map<String, Object> boy = sportsChildBody(sportsMale, "Bora", "Ak", false, null);
        applicant(boy).put("gender", "MALE");
        submit(parent, boy);
        // Courses for everyone take both, and the other types never look at the gender.
        submit(parent, sportsChildBody(sportsTryout, "Gul", "Ak", false, null));
        Map<String, Object> boyInArt = childBody(art, "Bora", "Ak");
        applicant(boyInArt).put("gender", "MALE");
        submit(parent, boyInArt);
    }

    @Test
    void guardianRules() throws Exception {
        Login parent = plainUser();
        Map<String, Object> noGuardian = childBody(art, "Ece", "Gur");
        noGuardian.remove("guardian");
        assertThat(refused(parent, noGuardian, 400)).isEqualTo("GUARDIAN_REQUIRED");

        Map<String, Object> noConsent = childBody(art, "Ece", "Gur");
        consents(noConsent).remove("guardianConsent");
        assertThat(refused(parent, noConsent, 400)).isEqualTo("GUARDIAN_CONSENT_REQUIRED");
        consents(noConsent).put("guardianConsent", false);
        assertThat(refused(parent, noConsent, 400)).isEqualTo("GUARDIAN_CONSENT_REQUIRED");

        Map<String, Object> halfBody = childBody(art, "Ece", "Gur");
        @SuppressWarnings("unchecked")
        Map<String, Object> half = (Map<String, Object>) halfBody.get("guardian");
        half.remove("phone");
        assertThat(refused(parent, halfBody, 400)).isEqualTo("VALIDATION_FAILED");

        // An adult may not send a guardian block.
        Map<String, Object> adultWithGuardian = childBody(edu, "Okan", "Gur");
        applicant(adultWithGuardian).put("birthDate", birthYearsAgo(30));
        applicant(adultWithGuardian).put("grade", 12);
        assertThat(refused(parent, adultWithGuardian, 400)).isEqualTo("GUARDIAN_NOT_ALLOWED");

        // Exactly 18 today is an adult, one day short of 18 is a minor.
        Map<String, Object> eighteen = adultBody(edu, "Tam", "Onsekiz");
        applicant(eighteen).put("birthDate", LocalDate.now().minusYears(18).toString());
        applicant(eighteen).put("grade", 12);
        submit(parent, eighteen);
        Map<String, Object> almost = adultBody(edu, "Neredeyse", "Onsekiz");
        applicant(almost).put("birthDate", LocalDate.now().minusYears(18).plusDays(1).toString());
        applicant(almost).put("grade", 12);
        assertThat(refused(parent, almost, 400)).isEqualTo("GUARDIAN_REQUIRED");
        // A consent checkbox that does not apply is ignored (no record is written).
        Map<String, Object> grownUp = adultBody(edu, "Hakan", "Ok");
        applicant(grownUp).put("grade", 12);
        consents(grownUp).put("guardianConsent", true);
        String id = applicationId(submit(parent, grownUp));
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid", String.class, id)).containsExactly("PRIVACY_NOTICE");
    }

    @Test
    void supportNeedsCanBeGivenForEveryTypeButHeightAndWeightAreSportsOnly() throws Exception {
        Login parent = plainUser();
        String support = "Has ADHD, works best near the front";
        Map<String, Object> body = sportsChildBody(art, "Deniz", "Kaya", true, support);
        @SuppressWarnings("unchecked")
        Map<String, Object> health = (Map<String, Object>) body.get("health");

        // Height or weight on a non-sports application is refused.
        assertThat(refused(parent, body, 400)).isEqualTo("BODY_MEASURES_SPORTS_ONLY");
        health.remove("heightCm");
        assertThat(refused(parent, body, 400)).isEqualTo("BODY_MEASURES_SPORTS_ONLY");
        health.remove("weightKg");

        // Support needs alone still need the health-data consent.
        consents(body).remove("healthDataConsent");
        assertThat(refused(parent, body, 400)).isEqualTo("HEALTH_CONSENT_REQUIRED");
        consents(body).put("healthDataConsent", true);

        String json = submit(parent, body);
        String id = applicationId(json);
        assertThat(read(json, "$.health.supportNeedsText")).isEqualTo(support);
        assertThat(json).doesNotContain("\"heightCm\":1").doesNotContain("\"weightKg\":3");
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid order by consent_type", String.class, id))
                .containsExactly("GUARDIAN_FOR_MINOR", "HEALTH_DATA", "PRIVACY_NOTICE");
        String stored = jdbc.queryForObject("select support_needs_text from application_health where application_id = ?::uuid", String.class, id);
        assertThat(stored).startsWith("v1:").doesNotContain("ADHD");
        assertThat(jdbc.queryForObject("select height_cm is null and weight_kg is null from application_health where application_id = ?::uuid",
                Boolean.class, id)).isTrue();

        // The provider sees it in the detail view.
        String detail = getAs(org.owner(), providerBase(org) + id);
        assertThat(read(detail, "$.health.supportNeedsText")).isEqualTo(support);

        // The block stays optional for non-sports courses.
        submit(parent, childBody(art, "Ozan", "Kaya"));
    }

    @Test
    void healthDataRulesForSportsAndItsConsent() throws Exception {
        Login parent = plainUser();
        Map<String, Object> noMeasures = sportsChildBody(sportsTryout, "Ece", "Sag", false, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> h = (Map<String, Object>) noMeasures.get("health");
        h.remove("weightKg");
        // Height and weight come both or neither.
        assertThat(refused(parent, noMeasures, 400)).isEqualTo("BODY_MEASURES_BOTH_OR_NONE");

        // Owner decision 2026-12-06: the health block is optional for sports too.
        String noHealthJson = submit(parent, childBody(sportsTryout, "Ada", "Sag"));
        String noHealthId = applicationId(noHealthJson);
        assertThat(jdbc.queryForObject("select count(*) from application_health where application_id = ?::uuid", Integer.class, noHealthId)).isZero();
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid", String.class, noHealthId))
                .doesNotContain("HEALTH_DATA");

        // Only the support-needs answer, no height and weight.
        Map<String, Object> supportOnly = sportsChildBody(sportsTryout, "Eda", "Sag", true, "Asthma");
        @SuppressWarnings("unchecked")
        Map<String, Object> so = (Map<String, Object>) supportOnly.get("health");
        so.remove("heightCm");
        so.remove("weightKg");
        String supportOnlyId = applicationId(submit(parent, supportOnly));
        assertThat(jdbc.queryForObject("select height_cm is null and weight_kg is null from application_health where application_id = ?::uuid",
                Boolean.class, supportOnlyId)).isTrue();
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid", String.class, supportOnlyId))
                .contains("HEALTH_DATA");

        Map<String, Object> noConsent = sportsChildBody(sportsTryout, "Ece", "Sag", false, null);
        consents(noConsent).remove("healthDataConsent");
        assertThat(refused(parent, noConsent, 400)).isEqualTo("HEALTH_CONSENT_REQUIRED");

        assertThat(refused(parent, sportsChildBody(sportsTryout, "Ece", "Sag", false, "text without needs"), 400))
                .isEqualTo("SUPPORT_NEEDS_TEXT_WITHOUT_NEEDS");
        Map<String, Object> tall = sportsChildBody(sportsTryout, "Ece", "Sag", false, null);
        @SuppressWarnings("unchecked")
        Map<String, Object> health = (Map<String, Object>) tall.get("health");
        health.put("heightCm", 20);
        assertThat(refused(parent, tall, 400)).isEqualTo("VALIDATION_FAILED");
        health.put("heightCm", 140);
        health.put("weightKg", 5);
        assertThat(refused(parent, tall, 400)).isEqualTo("VALIDATION_FAILED");

        // Support needs without a description is fine ("never required to describe them").
        String ok = submit(parent, sportsChildBody(sportsTryout, "Ece", "Sag", true, null));
        assertThat(read(ok, "$.health.hasSupportNeeds")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select support_needs_text is null from application_health where application_id = ?::uuid", Boolean.class, applicationId(ok))).isTrue();
        // A health checkbox on a non-sports application is ignored.
        Map<String, Object> art2 = childBody(art, "Ece", "Sag");
        consents(art2).put("healthDataConsent", true);
        assertThat(jdbc.queryForList("select consent_type from consent_record where application_id = ?::uuid", String.class, applicationId(submit(parent, art2))))
                .doesNotContain("HEALTH_DATA");
    }

    @Test
    void healthWarningsMustBeAcknowledged() throws Exception {
        Login parent = plainUser();
        Map<String, Object> body = sportsChildBody(sportsWarn, "Ece", "Uyari", false, null);
        assertThat(refused(parent, body, 400)).isEqualTo("HEALTH_WARNINGS_NOT_ACKNOWLEDGED");
        body.put("healthWarningsAcknowledged", false);
        assertThat(refused(parent, body, 400)).isEqualTo("HEALTH_WARNINGS_NOT_ACKNOWLEDGED");
        body.put("healthWarningsAcknowledged", true);
        String json = submit(parent, body);
        assertThat(read(json, "$.healthWarningsAcknowledged")).isEqualTo("true");
        assertThat(jdbc.queryForObject("select health_warnings_acknowledged_at is not null from application where id = ?::uuid", Boolean.class, applicationId(json))).isTrue();
        // A course without warnings does not store an acknowledgement.
        Map<String, Object> plain = childBody(art, "Ece", "Uyari");
        plain.put("healthWarningsAcknowledged", true);
        assertThat(read(submit(parent, plain), "$.healthWarningsAcknowledged")).isEqualTo("false");
    }

    @Test
    void selfMeansTheAccountHolder() throws Exception {
        Login me = plainUser(); // registered as Test Person, born 1990-05-17
        Map<String, Object> self = adultBody(eduAll, "TEST", "person");
        applicant(self).put("birthDate", "1990-05-17");
        applicant(self).put("grade", 13);
        self.put("relationship", "SELF");
        assertThat(read(submit(me, self), "$.relationship")).isEqualTo("SELF");

        Map<String, Object> other = adultBody(eduAll, "Someone", "Else");
        applicant(other).put("grade", 13);
        other.put("relationship", "SELF");
        assertThat(refused(me, other, 400)).isEqualTo("SELF_APPLICANT_MISMATCH");
        Map<String, Object> wrongDate = adultBody(eduAll, "Test", "Person");
        applicant(wrongDate).put("grade", 12);
        wrongDate.put("relationship", "SELF");
        assertThat(refused(me, wrongDate, 400)).isEqualTo("SELF_APPLICANT_MISMATCH");
    }

    @Test
    void formValidationAndMassAssignment() throws Exception {
        Login parent = plainUser();
        Map<String, Object> spaced = childBody(art, "  Elif   Nur ", " Demir ");
        assertThat(read(submit(parent, spaced), "$.applicant.firstName")).isEqualTo("Elif Nur");
        Map<String, Object> digits = childBody(art, "Elif2", "Demir");
        assertThat(refused(parent, digits, 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> noConsents = childBody(art, "Bir", "Iki");
        noConsents.remove("consents");
        assertThat(refused(parent, noConsents, 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> badPhone = childBody(art, "Bir", "Iki");
        applicant(badPhone).put("phone", "12345");
        assertThat(refused(parent, badPhone, 400)).isEqualTo("INVALID_PHONE");
        Map<String, Object> phone = childBody(art, "Bir", "Uc");
        applicant(phone).put("phone", "0212 555 01 02");
        assertThat(read(submit(parent, phone), "$.applicant.phone")).isEqualTo("+902125550102");

        // Nothing the server owns can be sent.
        for (String field : List.of("accountId", "status", "providerId", "version", "firstResponseAt", "tryout")) {
            Map<String, Object> body = childBody(art, "Mass", "Assign");
            body.put(field, field.equals("status") ? "ACCEPTED" : random());
            assertThat(refused(parent, body, 400)).as(field).isEqualTo("INVALID_REQUEST");
        }
        Map<String, Object> unknownNested = childBody(art, "Mass", "Assign");
        applicant(unknownNested).put("grade2", 4);
        assertThat(refused(parent, unknownNested, 400)).isEqualTo("INVALID_REQUEST");
        assertThat(jdbc.queryForObject("select count(*) from application where account_id = ?::uuid and applicant_first_name = 'Mass'", Integer.class, parent.accountId())).isZero();
    }

    // ---------------------------------------------------------------- which courses can be applied to

    @Test
    void onlyPublicCoursesOpenForApplicationsTakeApplications() throws Exception {
        Login parent = plainUser();
        String missing = submitRaw(parent, childBody(random(), "Ece", "Yok")).getResponse().getContentAsString();
        assertThat(read(missing, "$.code")).isEqualTo("COURSE_NOT_FOUND");
        // Draft, archived and the course of an inactive provider answer exactly like a course that does not exist.
        for (String hidden : List.of(draftCourse, archivedCourse, inactiveCourse)) {
            MvcResult r = submitRaw(parent, childBody(hidden, "Ece", "Yok"));
            assertThat(r.getResponse().getStatus()).isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).isEqualTo(missing);
        }
        assertThat(refused(parent, childBody(closedCourse, "Ece", "Yok"), 409)).isEqualTo("COURSE_NOT_ACCEPTING_APPLICATIONS");
        // An unpublished course goes back to 404.
        String c = course(org, "ART", null);
        submit(parent, childBody(c, "Ece", "Once"));
        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        assertThat(refused(parent, childBody(c, "Ece", "Sonra"), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(jdbc.queryForObject("select count(*) from application where account_id = ?::uuid", Integer.class, parent.accountId())).isEqualTo(1);
    }

    @Test
    void anUnverifiedAccountCannotApply() throws Exception {
        String login = registerAndLogin(uniqueEmail());
        String url = "/api/v1/accounts/" + read(login, "$.accountId") + "/applications";
        MvcResult r = mvc.perform(authed(postJson(url, toJson(childBody(art, "Ece", "Dogrula"))), read(login, "$.accessToken"))).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(403);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("EMAIL_NOT_VERIFIED");
        assertThat(mvc.perform(authed(get(url), read(login, "$.accessToken"))).andReturn().getResponse().getStatus()).isEqualTo(403);
    }

    // ---------------------------------------------------------------- duplicates and the daily limit

    @Test
    void oneActiveApplicationPerApplicantAndTurkishLettersAreFolded() throws Exception {
        Login parent = plainUser();
        String first = applicationId(submit(parent, childBody(art, "IŞIL", "KAYA")));
        assertThat(refused(parent, childBody(art, "IŞIL", "KAYA"), 409)).isEqualTo("DUPLICATE_APPLICATION");
        assertThat(refused(parent, childBody(art, "ışıl", "kaya"), 409)).isEqualTo("DUPLICATE_APPLICATION");
        assertThat(refused(parent, childBody(art, "Işıl", "Kaya"), 409)).isEqualTo("DUPLICATE_APPLICATION");
        // A second child of the same parent, another birth date for the same names, another course, another account: all fine.
        submit(parent, childBody(art, "Ayse", "Kaya"));
        Map<String, Object> otherBirth = childBody(art, "IŞIL", "KAYA");
        applicant(otherBirth).put("birthDate", birthYearsAgo(11));
        submit(parent, otherBirth);
        submit(parent, childBody(course(org, "ART", null), "IŞIL", "KAYA"));
        submit(plainUser(), childBody(art, "IŞIL", "KAYA"));

        // The database enforces it too (two requests racing past the check): same folded names, same applicant.
        assertThatThrownBy(() -> jdbc.update("insert into application (id, course_id, course_name_snapshot, provider_name_snapshot, account_id, status, "
                + "applicant_first_name, applicant_last_name, applicant_birth_date, applicant_gender, relationship) "
                + "select gen_random_uuid(), course_id, course_name_snapshot, provider_name_snapshot, account_id, 'SUBMITTED', 'ışıl', 'kaya', "
                + "applicant_birth_date, applicant_gender, relationship from application where id = ?::uuid", first))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Still blocked while ACCEPTED; allowed again after REMOVED, WITHDRAWN, REJECTED and LEFT.
        act(org.owner(), org, first, "accept");
        assertThat(refused(parent, childBody(art, "IŞIL", "KAYA"), 409)).isEqualTo("DUPLICATE_APPLICATION");
        act(org.owner(), org, first, "remove");
        String second = applicationId(submit(parent, childBody(art, "IŞIL", "KAYA")));
        assertThat(applicantPost(parent, second, "withdraw").getResponse().getStatus()).isEqualTo(200);
        String third = applicationId(submit(parent, childBody(art, "IŞIL", "KAYA")));
        act(org.owner(), org, third, "reject");
        String fourth = applicationId(submit(parent, childBody(art, "IŞIL", "KAYA")));
        act(org.owner(), org, fourth, "accept");
        assertThat(applicantPost(parent, fourth, "leave").getResponse().getStatus()).isEqualTo(200);
        submit(parent, childBody(art, "IŞIL", "KAYA"));
    }

    @Test
    void atMostTwentyApplicationsPerAccountPerDay() throws Exception {
        Login parent = plainUser();
        for (int i = 0; i < 20; i++) {
            submit(parent, childBody(art, name(i), "Limit"));
        }
        Map<String, Object> over = childBody(art, "Adz", "Limit");
        MvcResult r = submitRaw(parent, over);
        assertThat(r.getResponse().getStatus()).isEqualTo(429);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("APPLICATION_LIMIT_REACHED");
        assertThat(r.getResponse().getHeader("Retry-After")).isNotNull();
        // Withdrawn ones still count, and it is per account.
        String first = jdbc.queryForObject("select id::text from application where account_id = ?::uuid limit 1", String.class, parent.accountId());
        assertThat(applicantPost(parent, first, "withdraw").getResponse().getStatus()).isEqualTo(200);
        assertThat(submitRaw(parent, over).getResponse().getStatus()).isEqualTo(429);
        submit(plainUser(), childBody(art, "Adz", "Limit"));
        // ...and not forever: once the applications are older than 24 hours the account is free again.
        jdbc.update("update application set submitted_at = now() - interval '25 hours' where account_id = ?::uuid", parent.accountId());
        submit(parent, over);
    }

    // ---------------------------------------------------------------- applicant actions

    @Test
    void withdrawAndLeaveOnlyFromTheirStatuses() throws Exception {
        Login parent = plainUser();
        String id = applicationId(submit(parent, childBody(art, "Ece", "Cekil")));
        assertThat(read(applicantPost(parent, id, "leave").getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_STATUS_TRANSITION");
        MvcResult w = applicantPost(parent, id, "withdraw");
        assertThat(w.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(w.getResponse().getContentAsString(), "$.status")).isEqualTo("WITHDRAWN");
        assertThat(jdbc.queryForObject("select final_status_at is not null from application where id = ?::uuid", Boolean.class, id)).isTrue();
        assertThat(read(applicantPost(parent, id, "withdraw").getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_STATUS_TRANSITION");
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and payload->>'status' = 'WITHDRAWN'", Integer.class,
                org.owner().accountId())).isGreaterThanOrEqualTo(1);

        String accepted = applicationId(submit(parent, childBody(art, "Ece", "Kabul")));
        act(org.owner(), org, accepted, "accept");
        assertThat(read(applicantPost(parent, accepted, "withdraw").getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_STATUS_TRANSITION");
        String rejected = applicationId(submit(parent, childBody(art, "Ece", "Red")));
        act(org.owner(), org, rejected, "reject");
        assertThat(applicantPost(parent, rejected, "withdraw").getResponse().getStatus()).isEqualTo(409);
        assertThat(applicantPost(parent, rejected, "leave").getResponse().getStatus()).isEqualTo(409);
        // Withdrawing from TRYOUT_PENDING and IN_REVIEW works.
        String tryout = applicationId(submit(parent, sportsChildBody(sportsTryout, "Ece", "Secme", false, null)));
        act(org.owner(), org, tryout, "review");
        MvcResult inv = act(org.owner(), org, tryout, "tryout-invitation", tryoutBody(versionOf(org.owner(), org, tryout), "Salon"));
        assertThat(inv.getResponse().getStatus()).isEqualTo(200);
        assertThat(applicantPost(parent, tryout, "withdraw").getResponse().getStatus()).isEqualTo(200);
        String review = applicationId(submit(parent, childBody(art, "Ece", "Inceleme")));
        act(org.owner(), org, review, "review");
        assertThat(applicantPost(parent, review, "withdraw").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void applicantListFiltersByStatusAndPages() throws Exception {
        Login parent = plainUser();
        String a = applicationId(submit(parent, childBody(art, "Bir", "Liste")));
        submit(parent, childBody(art, "Iki", "Liste"));
        submit(parent, childBody(art, "Uc", "Liste"));
        act(org.owner(), org, a, "reject");
        String base = "/api/v1/accounts/" + parent.accountId() + "/applications";
        assertThat(read(getAs(parent, base), "$.totalElements")).isEqualTo("3");
        assertThat(read(getAs(parent, base + "?status=REJECTED"), "$.totalElements")).isEqualTo("1");
        assertThat(read(getAs(parent, base + "?status=SUBMITTED&size=1"), "$.totalPages")).isEqualTo("2");
        assertThat(statusOf(parent, base + "?status=NOPE")).isEqualTo(400);
        assertThat(statusOf(parent, base + "?size=101")).isEqualTo(400);
        // Newest first.
        assertThat(read(getAs(parent, base), "$.items[0].applicantFirstName")).isEqualTo("Uc");
    }

    // ---------------------------------------------------------------- provider side

    @Test
    void everyLegalAndIllegalMoveOnACourseWithoutTryouts() throws Exception {
        Login parent = plainUser();
        String id = applicationId(submit(parent, childBody(art, "Ece", "Gecis")));
        assertThat(actExpect(org.owner(), org, id, "remove", 409)).isEqualTo("INVALID_STATUS_TRANSITION"); // not accepted yet
        act(org.owner(), org, id, "review");
        assertThat(actExpect(org.owner(), org, id, "review", 409)).isEqualTo("INVALID_STATUS_TRANSITION");
        // No tryouts on this course.
        MvcResult inv = act(org.owner(), org, id, "tryout-invitation", tryoutBody(versionOf(org.owner(), org, id), "Salon"));
        assertThat(inv.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(inv.getResponse().getContentAsString(), "$.code")).isEqualTo("TRYOUT_NOT_REQUIRED");
        act(org.owner(), org, id, "accept");
        for (String action : List.of("review", "accept", "reject")) {
            assertThat(actExpect(org.owner(), org, id, action, 409)).as(action).isEqualTo("INVALID_STATUS_TRANSITION");
        }
        act(org.staff(), org, id, "remove");
        for (String action : List.of("review", "accept", "reject", "remove")) {
            assertThat(actExpect(org.owner(), org, id, action, 409)).as(action).isEqualTo("INVALID_STATUS_TRANSITION");
        }

        // Accept straight from SUBMITTED, and reject from SUBMITTED and IN_REVIEW with and without a reason.
        String direct = applicationId(submit(parent, childBody(art, "Ece", "Dogrudan")));
        assertThat(read(act(org.owner(), org, direct, "accept"), "$.status")).isEqualTo("ACCEPTED");
        String r1 = applicationId(submit(parent, childBody(art, "Ece", "RedBir")));
        MvcResult rejected = act(org.owner(), org, r1, "reject", "{\"version\":0,\"reason\":\"COURSE_FULL\",\"note\":\"Maybe next term\"}");
        assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(applicantGet(parent, r1), "$.rejectionReason")).isEqualTo("COURSE_FULL");
        assertThat(read(applicantGet(parent, r1), "$.rejectionNote")).isEqualTo("Maybe next term");
        assertThat(jdbc.queryForObject("select final_status_at is not null and first_response_at is not null from application where id = ?::uuid", Boolean.class, r1)).isTrue();
        assertThat(mail.noticeCount(parent.email(), Kind.REJECTED)).isGreaterThanOrEqualTo(1);
        String r2 = applicationId(submit(parent, childBody(art, "Ece", "RedIki")));
        act(org.owner(), org, r2, "review");
        assertThat(read(act(org.owner(), org, r2, "reject"), "$.status")).isEqualTo("REJECTED");
        assertThat(JsonPath.<Object>read(applicantGet(parent, r2), "$.rejectionReason")).isNull();
        // A bad reason is an unreadable body.
        String r3 = applicationId(submit(parent, childBody(art, "Ece", "RedUc")));
        assertThat(act(org.owner(), org, r3, "reject", "{\"version\":0,\"reason\":\"BECAUSE\"}").getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void everyLegalAndIllegalMoveOnACourseWithTryouts() throws Exception {
        Login parent = plainUser();
        String id = applicationId(submit(parent, sportsChildBody(sportsTryout, "Can", "Secme", false, null)));
        // Invite straight from SUBMITTED is allowed, accept before the tryout is not.
        assertThat(act(org.owner(), org, id, "tryout-invitation", tryoutBody(0, "Salon")).getResponse().getStatus()).isEqualTo(200);
        assertThat(actExpect(org.owner(), org, id, "review", 409)).isEqualTo("INVALID_STATUS_TRANSITION");
        MvcResult rejected = act(org.owner(), org, id, "reject", "{\"version\":" + versionOf(org.owner(), org, id)
                + ",\"reason\":\"DID_NOT_ATTEND_TRYOUT\"}");
        assertThat(rejected.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(rejected.getResponse().getContentAsString(), "$.rejectionReason")).isEqualTo("DID_NOT_ATTEND_TRYOUT");
        assertThat(JsonPath.<Object>read(applicantGet(parent, id), "$.tryout")).isNull(); // not TRYOUT_PENDING any more

        // Rejecting before the tryout is allowed too.
        String early = applicationId(submit(parent, sportsChildBody(sportsTryout, "Can", "Erken", false, null)));
        act(org.owner(), org, early, "review");
        assertThat(read(act(org.owner(), org, early, "reject"), "$.status")).isEqualTo("REJECTED");
    }

    @Test
    void optimisticLocking() throws Exception {
        Login parent = plainUser();
        String id = applicationId(submit(parent, childBody(art, "Ece", "Kilit")));
        // The version is required, and an old one conflicts.
        assertThat(read(act(org.owner(), org, id, "review", "{}").getResponse().getContentAsString(), "$.code")).isEqualTo("VERSION_REQUIRED");
        MvcResult stale = act(org.owner(), org, id, "review", "{\"version\":7}");
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(stale.getResponse().getContentAsString(), "$.code")).isEqualTo("STALE_VERSION");
        assertThat(read(getAs(org.owner(), providerBase(org) + id), "$.status")).isEqualTo("SUBMITTED");

        // The provider reads version v, the applicant withdraws meanwhile, the provider's accept with v conflicts.
        int v = versionOf(org.owner(), org, id);
        assertThat(applicantPost(parent, id, "withdraw").getResponse().getStatus()).isEqualTo(200);
        MvcResult late = act(org.owner(), org, id, "accept", "{\"version\":" + v + "}");
        assertThat(late.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(late.getResponse().getContentAsString(), "$.code")).isEqualTo("STALE_VERSION");
        assertThat(read(getAs(org.owner(), providerBase(org) + id), "$.status")).isEqualTo("WITHDRAWN");
        // Two managers with the same version: the second one loses.
        String id2 = applicationId(submit(parent, childBody(art, "Ece", "Kilitiki")));
        int v2 = versionOf(org.owner(), org, id2);
        assertThat(act(org.owner(), org, id2, "review", "{\"version\":" + v2 + "}").getResponse().getStatus()).isEqualTo(200);
        assertThat(act(org.staff(), org, id2, "review", "{\"version\":" + v2 + "}").getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void theProviderListFiltersAndStaysInsideItsOwnCourses() throws Exception {
        Login parent = plainUser();
        String a = applicationId(submit(parent, childBody(art, "Ece", "Liste")));
        String b = applicationId(submit(parent, sportsChildBody(sportsTryout, "Can", "Liste", false, null)));
        act(org.owner(), org, a, "review");
        String base = "/api/v1/providers/" + org.providerId() + "/applications";
        String all = getAs(org.staff(), base + "?size=100");
        assertThat(all).contains(a).contains(b);
        assertThat(getAs(org.owner(), base + "?courseId=" + art + "&size=100")).contains(a).doesNotContain(b);
        assertThat(getAs(org.owner(), base + "?status=IN_REVIEW&size=100")).contains(a).doesNotContain(b);
        assertThat(getAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + sportsTryout + "/applications?status=SUBMITTED&size=100"))
                .contains(b).doesNotContain(a);
        // Another provider sees none of it, and its course id is a 404 under mine.
        Org other = org();
        String otherCourse = course(other, "ART", null);
        assertThat(read(getAs(other.owner(), "/api/v1/providers/" + other.providerId() + "/applications"), "$.totalElements")).isEqualTo("0");
        assertThat(statusOf(org.owner(), base + "?courseId=" + otherCourse)).isEqualTo(404);
        assertThat(statusOf(org.owner(), "/api/v1/providers/" + org.providerId() + "/courses/" + otherCourse + "/applications")).isEqualTo(404);
        assertThat(statusOf(other.owner(), "/api/v1/providers/" + other.providerId() + "/applications/" + a)).isEqualTo(404);
        assertThat(statusOf(other.owner(), base)).isEqualTo(403);
        assertThat(statusOf(parent, base)).isEqualTo(403);
        assertThat(statusOf(admin(), base)).isEqualTo(403);
    }

    @Test
    void aCourseWithApplicationsStillCannotBeDeleted() throws Exception {
        Login parent = plainUser();
        String c = course(org, "ART", null);
        submit(parent, childBody(c, "Ece", "Silme"));
        courseAction(org.owner(), org.providerId(), c, "unpublish", 200);
        MvcResult r = mvc.perform(authed(delete("/api/v1/providers/" + org.providerId() + "/courses/" + c), org.owner().token())).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_HAS_APPLICATIONS");
    }

    // ---------------------------------------------------------------- privacy

    @Test
    void nothingPersonalLeaksIntoTheLogEmailsNotificationsOrTheProviderView() throws Exception {
        Login parent = plainUser();
        String secretName = "Zeynepsecret";
        String secretText = "PrivateSupportText";
        String id = applicationId(submit(parent, sportsChildBody(sportsTryout, secretName, "Gizlisoyad", true, secretText)));
        act(org.owner(), org, id, "review");
        assertThat(act(org.owner(), org, id, "tryout-invitation", tryoutBody(versionOf(org.owner(), org, id), "Salon")).getResponse().getStatus()).isEqualTo(200);
        act(org.owner(), org, id, "accept");
        act(org.owner(), org, id, "remove");

        String log = jdbc.queryForObject("select coalesce(string_agg(action || ' ' || coalesce(details::text, ''), ' | '), '') from activity_log where target_id = ?::uuid",
                String.class, id);
        assertThat(log).contains("APPLICATION_SUBMITTED").contains("APPLICATION_STATUS_CHANGED").contains("REMOVED")
                .doesNotContain(secretName).doesNotContain("Gizlisoyad").doesNotContain(secretText).doesNotContain("140").doesNotContain("35.5")
                .doesNotContain("Guardian").doesNotContain("Salon");
        assertThat(jdbc.queryForObject("select count(*) from activity_log where target_id = ?::uuid and provider_id = ?::uuid", Integer.class, id, org.providerId())).isEqualTo(5);

        String notifications = jdbc.queryForObject("select coalesce(string_agg(payload::text, ' '), '') from notification where payload->>'applicationId' = ?", String.class, id);
        assertThat(notifications).contains(id).doesNotContain(secretName).doesNotContain(secretText).doesNotContain("Salon");

        for (ApplicationNoticeEmail notice : mail.notices(parent.email())) {
            String text = EmailTemplates.applicationSubject(notice) + EmailTemplates.applicationBody(notice);
            assertThat(text).doesNotContain(secretName).doesNotContain(secretText).doesNotContain("Gizlisoyad").doesNotContain("140")
                    .doesNotContain("Bring sports shoes").doesNotContain(parent.email());
        }
        for (ApplicationNoticeEmail notice : mail.notices(org.owner().email())) {
            String text = EmailTemplates.applicationBody(notice);
            assertThat(text).doesNotContain(secretName).doesNotContain(secretText).doesNotContain("Gizlisoyad");
        }

        // Provider views never show the account behind the application.
        String list = getAs(org.owner(), "/api/v1/providers/" + org.providerId() + "/applications?size=100");
        String detail = getAs(org.owner(), providerBase(org) + id);
        assertThat(list + detail).doesNotContain(parent.email()).doesNotContain(parent.accountId()).doesNotContain("accountId").doesNotContain("email");
        // The applicant's list never shows the health data or the support text.
        assertThat(getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/applications")).doesNotContain(secretText);
    }

    // ---------------------------------------------------------------- deletion

    @Test
    void deletingAProviderDeletesItsApplicationsAndTellsTheApplicants() throws Exception {
        Org doomed = org();
        String c = course(doomed, "ART", null);
        Login parent = plainUser();
        String id = applicationId(submit(parent, childBody(c, "Ece", "Silinen")));
        assertThat(jdbc.queryForObject("select count(*) from consent_record where application_id = ?::uuid", Integer.class, id)).isEqualTo(2);
        MvcResult del = mvc.perform(authed(deleteJson("/api/v1/providers/" + doomed.providerId(), "{\"password\":\"" + PASSWORD + "\"}"), doomed.owner().token())).andReturn();
        assertThat(del.getResponse().getStatus()).as(del.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from application where id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from consent_record where application_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from notification where account_id = ?::uuid and payload->>'status' = 'COURSE_UNAVAILABLE'", Integer.class,
                parent.accountId())).isEqualTo(1);
        assertThat(read(getAs(parent, "/api/v1/accounts/" + parent.accountId() + "/applications"), "$.totalElements")).isEqualTo("0");
    }

    @Test
    void deletingTheAccountDeletesItsApplications() throws Exception {
        Login parent = plainUser();
        String id = applicationId(submit(parent, sportsChildBody(sportsTryout, "Ece", "Hesap", true, "Some text")));
        MvcResult del = mvc.perform(authed(deleteJson("/api/v1/accounts/" + parent.accountId(), "{\"password\":\"" + PASSWORD + "\"}"), parent.token())).andReturn();
        assertThat(del.getResponse().getStatus()).as(del.getResponse().getContentAsString()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from application where id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from application_health where application_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from activity_log where target_id = ?::uuid", Integer.class, id)).isZero();
    }
}
