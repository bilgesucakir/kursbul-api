package com.kursbul.api.stats;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The provider stats (API step 9a, doc 22) with seeded data. Applications, counters, conversations and demand rows are
 * inserted directly (so dates, statuses and ages are exact); the courses, providers and accounts go through the API. Two
 * providers: A (the one under test) and B (its numbers must never show up in A's answers).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ProviderStatsTest extends SearchTestBase {

    @Autowired
    private Clock clock;

    private Login ownerA;
    private Login staffA;
    private Login ownerB;
    private Login admin;
    private Login stranger;
    private String providerA;
    private String providerB;
    private String cTry;
    private String cSport;
    private String cMusic;
    private String cEdu;
    private String cDraft;
    private String cB;
    private LocalDate today;
    private Instant now;
    private String applicantAccount;
    private final AtomicInteger names = new AtomicInteger();
    private int districtA;
    private int districtB;
    private int branchSports;
    private int branchMusic;
    private int branchArt;

    @BeforeEach
    void fixture() throws Exception {
        if (providerA != null) {
            return;
        }
        today = StatsDays.today(clock);
        now = clock.instant();
        districtA = districtId(7, 0);
        districtB = districtId(7, 2);
        branchSports = branchOf("SPORTS");
        branchMusic = branchOf("MUSIC");
        branchArt = branchOf("ART");
        ownerA = manager();
        staffA = manager();
        ownerB = manager();
        admin = admin();
        stranger = plainUser();
        applicantAccount = plainUser().accountId();

        String a = createProviderNamed(ownerA, "SCHOOL", "A " + newTag());
        addMember(a, staffA.accountId(), "STAFF");
        String venueA = venue(ownerA, a, districtA, centreLat(districtA), centreLng(districtA), true, true, null, "Test Sokak 1", "Hall");
        cTry = course(ownerA, a, "SPORTS", b -> {
            b.put("tryoutRequired", true);
            b.put("capacity", 20);
        });
        cSport = course(ownerA, a, "SPORTS", b -> {
            b.put("capacity", 10);
            venuePrice(b, venueA, 200);
        });
        cMusic = course(ownerA, a, "MUSIC", b -> {
            b.put("lessonFormat", "ONE_TO_ONE");
            b.put("capacity", 5);
            venuePrice(b, venueA, 150);
        });
        cEdu = course(ownerA, a, "EDUCATION", b -> b.put("capacity", 30));
        cDraft = draft(ownerA, a, courseBody("SPORTS", "Draft " + newTag()));

        String b = createProviderNamed(ownerB, "CLUB", "B " + newTag());
        venue(ownerB, b, districtB, centreLat(districtB), centreLng(districtB), true, true, null, "Test Sokak 2", "Hall");
        cB = course(ownerB, b, "SPORTS", null);
        providerB = b;
        providerA = a;

        seedApplicationsOfA();
        seedCountersAndChat();
        seedB();
        seedDemand();
        seedRivals();
    }

    private String course(Login owner, String providerId, String type, java.util.function.Consumer<Map<String, Object>> tweak) throws Exception {
        Map<String, Object> body = courseBody(type, "Kurs " + newTag());
        if (tweak != null) {
            tweak.accept(body);
        }
        return publish(owner, providerId, body);
    }

    private void venuePrice(Map<String, Object> b, String venue, int monthly) {
        b.put("locationMode", "VENUE");
        b.put("locationId", venue);
        b.put("free", false);
        b.put("priceAmount", monthly);
        b.put("billingPeriod", "MONTHLY");
        b.put("currency", "TRY");
    }

    // ---------------------------------------------------------------- seed helpers

    private record App(String course, String status, Instant submitted, int age, String gender, Integer grade, boolean support, String reason,
                       Instant firstResponse, Instant finalAt, boolean accepted, boolean tryout) {

        App(String course, String status, Instant submitted, int age) {
            this(course, status, submitted, age, "FEMALE", null, false, null, null, null, false, false);
        }

        App gender(String g) {
            return new App(course, status, submitted, age, g, grade, support, reason, firstResponse, finalAt, accepted, tryout);
        }

        App grade(int g) {
            return new App(course, status, submitted, age, gender, g, support, reason, firstResponse, finalAt, accepted, tryout);
        }

        App withSupport() {
            return new App(course, status, submitted, age, gender, grade, true, reason, firstResponse, finalAt, accepted, tryout);
        }

        App reason(String r) {
            return new App(course, status, submitted, age, gender, grade, support, r, firstResponse, finalAt, accepted, tryout);
        }

        App response(Instant at) {
            return new App(course, status, submitted, age, gender, grade, support, reason, at, finalAt, accepted, tryout);
        }

        App ended(Instant at) {
            return new App(course, status, submitted, age, gender, grade, support, reason, firstResponse, at, accepted, tryout);
        }

        App wasAccepted() {
            return new App(course, status, submitted, age, gender, grade, support, reason, firstResponse, finalAt, true, tryout);
        }

        App withTryout() {
            return new App(course, status, submitted, age, gender, grade, support, reason, firstResponse, finalAt, accepted, true);
        }
    }

    private static OffsetDateTime odt(Instant i) {
        return i == null ? null : OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private void insert(App a) {
        UUID id = UUID.randomUUID();
        int n = names.incrementAndGet();
        LocalDate birth = a.submitted().atZone(StatsDays.ZONE).toLocalDate().minusYears(a.age()).minusDays(40);
        jdbc.update("insert into application (id, course_id, course_name_snapshot, provider_name_snapshot, account_id, status, applicant_first_name, "
                        + "applicant_last_name, applicant_birth_date, applicant_gender, applicant_grade, relationship, rejection_reason, first_response_at, "
                        + "final_status_at, accepted_at, tryout_at, submitted_at) values (?, ?::uuid, 'c', 'p', ?::uuid, ?, ?, ?, ?, ?, ?, 'CHILD', ?, ?, ?, ?, ?, ?)",
                id, a.course(), applicantAccount, a.status(), "Fn" + n, "Ln" + n, birth, a.gender(), a.grade(), a.reason(), odt(a.firstResponse()), odt(a.finalAt()),
                a.accepted() ? odt(a.submitted().plusSeconds(7200)) : null, a.tryout() ? odt(a.submitted().plusSeconds(3600)) : null, odt(a.submitted()));
        if (a.support()) {
            jdbc.update("insert into application_health (application_id, has_support_needs) values (?, true)", id);
        }
    }

    private Instant ago(int days, int minutes) {
        return now.minusSeconds(days * 86_400L + minutes * 60L);
    }

    private void many(int times, java.util.function.IntFunction<App> make) {
        for (int i = 0; i < times; i++) {
            insert(make.apply(i));
        }
    }

    private void seedApplicationsOfA() {
        // cTry: sports with tryouts, 10-year-olds, 17 applications in the last 30 days (+ one from 100 days ago).
        many(3, i -> new App(cTry, "SUBMITTED", ago(5, i), 10));
        many(2, i -> new App(cTry, "IN_REVIEW", ago(5, 10 + i), 10).response(ago(5, 10 + i).plusSeconds(7200)));
        many(4, i -> new App(cTry, "TRYOUT_PENDING", ago(5, 20 + i), 10).response(ago(5, 20 + i).plusSeconds(14400)).withTryout());
        many(2, i -> new App(cTry, "ACCEPTED", ago(5, 30 + i), 10).response(ago(5, 30 + i).plusSeconds(7200)).wasAccepted().withTryout());
        insert(new App(cTry, "REJECTED", ago(5, 40), 10).reason("DID_NOT_ATTEND_TRYOUT").response(ago(5, 40).plusSeconds(7200)).ended(ago(2, 0)).withTryout());
        insert(new App(cTry, "REJECTED", ago(5, 41), 10).reason("TRYOUT_RESULT").response(ago(5, 41).plusSeconds(7200)).ended(ago(2, 0)).withTryout());
        insert(new App(cTry, "REJECTED", ago(5, 42), 10).response(ago(5, 42).plusSeconds(7200)).ended(ago(2, 0)));
        insert(new App(cTry, "LEFT", ago(5, 43), 10).response(ago(5, 43).plusSeconds(7200)).wasAccepted().ended(ago(2, 0)));
        insert(new App(cTry, "REMOVED", ago(5, 44), 10).response(ago(5, 44).plusSeconds(7200)).wasAccepted().ended(ago(35, 0)));
        insert(new App(cTry, "WITHDRAWN", ago(5, 45), 10).ended(ago(4, 0)));
        insert(new App(cTry, "ACCEPTED", ago(100, 0), 10).response(ago(100, 0).plusSeconds(7200)).wasAccepted().withTryout());

        // cSport: 16 applications; ages 7 x3, 11 x6, 14 x2, 17 x5; 3 boys; 3 with support needs.
        many(3, i -> new App(cSport, "SUBMITTED", ago(3, i), 7).gender(i == 0 ? "MALE" : "FEMALE").withSupport());
        many(6, i -> new App(cSport, "SUBMITTED", ago(3, 10 + i), 11).gender(i < 2 ? "MALE" : "FEMALE"));
        many(2, i -> new App(cSport, "SUBMITTED", ago(3, 20 + i), 14));
        many(5, i -> new App(cSport, "SUBMITTED", ago(3, 30 + i), 17));

        // cEdu: 14 applications by grade, 8 x6, 9 x2, 11 x1, 12 x5. cMusic: 4 applications, one with support needs.
        many(6, i -> new App(cEdu, "SUBMITTED", ago(4, i), 14).grade(8));
        many(2, i -> new App(cEdu, "SUBMITTED", ago(4, 10 + i), 15).grade(9));
        insert(new App(cEdu, "SUBMITTED", ago(4, 20), 17).grade(11));
        many(5, i -> new App(cEdu, "SUBMITTED", ago(4, 30 + i), 18).grade(12));
        many(4, i -> {
            App a = new App(cMusic, "SUBMITTED", ago(6, i), 9);
            return i == 0 ? a.withSupport() : a;
        });
    }

    private void seedCountersAndChat() throws Exception {
        jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) values (?::uuid, ?, 100, 20, 4, 12)",
                cSport, today.minusDays(5));
        jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) values (?::uuid, ?, 50, 10, 2, 8)",
                cSport, today.minusDays(2));
        // The 30 days before the default period.
        jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) values (?::uuid, ?, 60, 10, 1, 2)",
                cSport, today.minusDays(40));
        jdbc.update("insert into course_daily_counter (course_id, day, page_views) values (?::uuid, ?, 3)", cTry, today.minusDays(1));

        // Three conversations of A: replies after 2 h and 4 h, one never answered.
        conversation(ago(3, 0), 7200);
        conversation(ago(2, 0), 14400);
        conversation(ago(1, 0), -1);
    }

    private void conversation(Instant firstUserMessage, int replyAfterSeconds) throws Exception {
        String user = plainUser().accountId();
        UUID conv = UUID.randomUUID();
        jdbc.update("insert into conversation (id, provider_id, user_account_id, started_by, created_at, last_message_at) values (?, ?::uuid, ?::uuid, 'USER', ?, ?)",
                conv, providerA, user, odt(firstUserMessage), odt(firstUserMessage));
        jdbc.update("insert into message (id, conversation_id, sender_side, body, created_at) values (?, ?, 'USER', 'x', ?)", UUID.randomUUID(), conv, odt(firstUserMessage));
        if (replyAfterSeconds > 0) {
            jdbc.update("insert into message (id, conversation_id, sender_side, body, created_at) values (?, ?, 'PROVIDER', 'x', ?)", UUID.randomUUID(), conv,
                    odt(firstUserMessage.plusSeconds(replyAfterSeconds)));
        }
    }

    private void seedB() {
        many(12, i -> new App(cB, "SUBMITTED", ago(2, i), 10));
        jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) values (?::uuid, ?, 1000, 500, 100, 50)",
                cB, today.minusDays(2));
    }

    private LocalDate recent(DayOfWeek day) {
        return today.minusDays(1).with(TemporalAdjusters.previousOrSame(day));
    }

    private void demand(LocalDate day, int district, int branch, String band, boolean disability, int searches, int zero, double avg) {
        int city = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, district);
        jdbc.update("insert into demand_daily (day, city_id, district_id, branch_id, age_band, gender, used_disability_filter, search_count, zero_result_count, avg_result_count) "
                + "values (?, ?, ?, ?, ?, 'ALL', ?, ?, ?, ?)", day, city, district, branch, band, disability, searches, zero, avg);
    }

    private void seedDemand() {
        LocalDate monday = recent(DayOfWeek.MONDAY);
        LocalDate saturday = recent(DayOfWeek.SATURDAY);
        demand(monday, districtA, branchSports, "AGE_6_9", false, 40, 10, 1.5);
        demand(saturday, districtA, branchSports, "AGE_10_12", false, 25, 5, 3.0);
        demand(saturday, districtA, branchSports, "AGE_10_12", true, 12, 0, 4.0);
        demand(monday, districtA, branchMusic, "ANY", false, 3, 3, 0.0);
        demand(saturday, districtA, branchArt, "AGE_13_15", false, 20, 20, 0.0);
        // Another district (not A's) and a day outside the period: never counted for A.
        demand(monday, districtId(7, 5), branchSports, "AGE_6_9", false, 1000, 0, 9.0);
        demand(today.minusDays(100), districtA, branchSports, "AGE_6_9", false, 500, 0, 9.0);
        // B's district: 10 searches, 3 with a disability filter (hidden).
        demand(monday, districtB, branchSports, "AGE_6_9", false, 10, 0, 6.0);
        demand(monday, districtB, branchSports, "AGE_10_12", true, 3, 0, 6.0);
    }

    /** Five other providers with a sports course in A's district, at 100, 200 ... 500 a month. */
    private void seedRivals() throws Exception {
        for (int i = 1; i <= 5; i++) {
            Login owner = manager();
            String pid = createProviderNamed(owner, "CLUB", "Rival " + newTag());
            String venue = venue(owner, pid, districtA, centreLat(districtA), centreLng(districtA), true, true, null, "Test Sokak 9", "Hall");
            int price = 100 * i;
            course(owner, pid, "SPORTS", b -> venuePrice(b, venue, price));
        }
    }

    // ---------------------------------------------------------------- calls

    private MvcResult call(Login who, String url) throws Exception {
        return mvc.perform(who == null ? getReq(url) : authed(getReq(url), who.token())).andReturn();
    }

    private String ok(Login who, String url) throws Exception {
        MvcResult r = call(who, url);
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private String stats(String endpoint, String query) {
        return "/api/v1/providers/" + providerA + "/stats/" + endpoint + (query == null || query.isEmpty() ? "" : "?" + query);
    }

    private static Map<String, Object> row(String json, String courseId) {
        List<Map<String, Object>> rows = JsonPath.read(json, "$.courses[?(@.courseId=='" + courseId + "')]");
        assertThat(rows).as("row of " + courseId).hasSize(1);
        return rows.get(0);
    }

    private static long num(Object o) {
        return ((Number) o).longValue();
    }

    private static double dbl(Object o) {
        return ((Number) o).doubleValue();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> sub(Map<String, Object> m, String key) {
        return (Map<String, Object>) m.get(key);
    }

    // ---------------------------------------------------------------- overview

    @Test
    void overviewShowsEveryCourseWithItsNumbersAndRanks() throws Exception {
        String json = ok(ownerA, stats("overview", null));
        assertThat(JsonPath.<List<String>>read(json, "$.courses[*].courseId")).containsExactlyInAnyOrder(cTry, cSport, cMusic, cEdu);
        assertThat((String) JsonPath.read(json, "$.period.to")).isEqualTo(today.toString());
        assertThat((String) JsonPath.read(json, "$.period.from")).isEqualTo(today.minusDays(29).toString());

        Map<String, Object> t = row(json, cTry);
        assertThat(num(t.get("capacity"))).isEqualTo(20);
        assertThat(num(t.get("acceptedViaApp"))).isEqualTo(3); // two in the period and one older
        assertThat(num(t.get("applications"))).isEqualTo(17);
        assertThat(num(t.get("submitted"))).isEqualTo(3);
        assertThat(num(t.get("inReview"))).isEqualTo(2);
        assertThat(num(t.get("waitingForTryout"))).isEqualTo(4);
        assertThat(num(sub(t, "rejected").get("total"))).isEqualTo(3);
        Map<String, Object> reasons = sub(sub(t, "rejected"), "byReason");
        assertThat(num(reasons.get("DID_NOT_ATTEND_TRYOUT"))).isEqualTo(1);
        assertThat(num(reasons.get("TRYOUT_RESULT"))).isEqualTo(1);
        assertThat(num(reasons.get("NONE"))).isEqualTo(1);
        assertThat(num(reasons.get("COURSE_FULL"))).isZero();
        assertThat(reasons).containsKeys("AGE_NOT_SUITABLE", "OTHER");
        assertThat(num(t.get("leftOrRemoved"))).isEqualTo(1); // the removal 35 days ago is outside the default 30 days
        assertThat(num(t.get("pageViews"))).isEqualTo(3);
        assertThat(num(t.get("popularityRank"))).isEqualTo(1);

        Map<String, Object> s = row(json, cSport);
        assertThat(s.get("waitingForTryout")).isNull(); // not a course with tryouts
        assertThat(num(s.get("pageViews"))).isEqualTo(30);
        assertThat(num(s.get("applications"))).isEqualTo(16);
        assertThat(num(s.get("popularityRank"))).isEqualTo(2);
        assertThat(num(row(json, cEdu).get("popularityRank"))).isEqualTo(3);
        assertThat(num(row(json, cMusic).get("popularityRank"))).isEqualTo(4);
        assertThat(row(json, cMusic).get("waitingForTryout")).isNull();

        // Totals, and the longer period that includes the removal and the older application.
        assertThat(num(JsonPath.<Number>read(json, "$.totals.applications"))).isEqualTo(17 + 16 + 14 + 4);
        assertThat(num(JsonPath.<Number>read(json, "$.totals.capacity"))).isEqualTo(20 + 10 + 5 + 30);
        String longer = ok(ownerA, stats("overview", "from=" + today.minusDays(129)));
        assertThat(num(row(longer, cTry).get("applications"))).isEqualTo(18);
        assertThat(num(row(longer, cTry).get("leftOrRemoved"))).isEqualTo(2);
    }

    @Test
    void overviewCountsHowManyAccountsSavedEachCourseAndNeverWho() throws Exception {
        String s1 = plainUser().accountId();
        String s2 = plainUser().accountId();
        for (String[] save : new String[][] {{s1, cSport}, {s2, cSport}, {s1, cTry}, {s1, cB}, {s2, cB}}) {
            jdbc.update("insert into saved_course (account_id, course_id) values (?::uuid, ?::uuid)", save[0], save[1]);
        }
        String json = ok(ownerA, stats("overview", null));
        assertThat(num(row(json, cSport).get("saveCount"))).isEqualTo(2);
        assertThat(num(row(json, cTry).get("saveCount"))).isEqualTo(1);
        assertThat(num(row(json, cMusic).get("saveCount"))).isZero();
        assertThat(num(JsonPath.<Number>read(json, "$.totals.saveCount"))).isEqualTo(3); // provider B's course is not counted
        assertThat(json).doesNotContain(s1).doesNotContain(s2).doesNotContain(cB);
        // The filter narrows the counts like the other numbers; staff see them too.
        assertThat(num(JsonPath.<Number>read(ok(ownerA, stats("overview", "courseId=" + cSport)), "$.totals.saveCount"))).isEqualTo(2);
        assertThat(num(row(ok(staffA, stats("overview", null)), cSport).get("saveCount"))).isEqualTo(2);
        // A saved course that is deleted leaves the count with it.
        jdbc.update("delete from saved_course where course_id = ?::uuid", cSport);
        assertThat(num(row(ok(ownerA, stats("overview", null)), cSport).get("saveCount"))).isZero();
    }

    @Test
    void overviewFiltersByTypeLessonFormatAndCourse() throws Exception {
        assertThat(JsonPath.<List<String>>read(ok(ownerA, stats("overview", "type=SPORTS")), "$.courses[*].courseId")).containsExactlyInAnyOrder(cTry, cSport);
        assertThat(JsonPath.<List<String>>read(ok(ownerA, stats("overview", "lessonFormat=ONE_TO_ONE")), "$.courses[*].courseId")).containsExactly(cMusic);
        assertThat(JsonPath.<List<String>>read(ok(ownerA, stats("overview", "type=EDUCATION&lessonFormat=ONE_TO_ONE")), "$.courses[*].courseId")).isEmpty();
        assertThat(JsonPath.<List<String>>read(ok(ownerA, stats("overview", "courseId=" + cEdu)), "$.courses[*].courseId")).containsExactly(cEdu);
        // An own draft is a valid filter: it has no numbers, so no rows.
        assertThat(JsonPath.<List<String>>read(ok(ownerA, stats("overview", "courseId=" + cDraft)), "$.courses[*].courseId")).isEmpty();
        // Rank is among the rows shown.
        assertThat(num(row(ok(ownerA, stats("overview", "courseId=" + cMusic)), cMusic).get("popularityRank"))).isEqualTo(1);
    }

    // ---------------------------------------------------------------- funnel

    @Test
    void funnelHasTheStepsTheRatesAndThePreviousPeriod() throws Exception {
        String json = ok(ownerA, stats("funnel", "courseId=" + cSport));
        Map<String, Object> cur = sub(row(json, cSport), "current");
        assertThat(num(cur.get("impressions"))).isEqualTo(150);
        assertThat(num(cur.get("pageViews"))).isEqualTo(30);
        assertThat(num(cur.get("contactTaps"))).isEqualTo(6);
        assertThat(num(cur.get("applyStarts"))).isEqualTo(20);
        assertThat(num(cur.get("applications"))).isEqualTo(16);
        Map<String, Object> rates = sub(cur, "rates");
        assertThat(dbl(rates.get("viewRate"))).isEqualTo(0.2);
        assertThat(dbl(rates.get("contactRate"))).isEqualTo(0.2);
        assertThat(dbl(rates.get("applyStartRate"))).isEqualTo(0.6667);
        assertThat(dbl(rates.get("applicationRate"))).isEqualTo(0.5333);
        assertThat(dbl(rates.get("submitRate"))).isEqualTo(0.8);

        Map<String, Object> prev = sub(row(json, cSport), "previous");
        assertThat(num(prev.get("impressions"))).isEqualTo(60);
        assertThat(num(prev.get("applications"))).isZero();
        assertThat(dbl(sub(prev, "rates").get("viewRate"))).isEqualTo(0.1667);
        assertThat(sub(prev, "rates").get("applicationRate")).isNotNull();
        assertThat((String) JsonPath.read(json, "$.previousPeriod.to")).isEqualTo(today.minusDays(30).toString());
        assertThat((String) JsonPath.read(json, "$.previousPeriod.from")).isEqualTo(today.minusDays(59).toString());
        assertThat(num(JsonPath.<Number>read(json, "$.total.impressions"))).isEqualTo(150);
        assertThat(num(JsonPath.<Number>read(json, "$.previousTotal.impressions"))).isEqualTo(60);
    }

    @Test
    void funnelRatesAreNullWithoutADenominatorAndTheTotalCoversTheWholeProviderOnly() throws Exception {
        String json = ok(ownerA, stats("funnel", null));
        // cEdu has no counters at all: zeros and null rates, not an error.
        Map<String, Object> edu = sub(row(json, cEdu), "current");
        assertThat(num(edu.get("impressions"))).isZero();
        assertThat(sub(edu, "rates").get("viewRate")).isNull();
        // B's 1000 impressions are not A's.
        assertThat(num(JsonPath.<Number>read(json, "$.total.impressions"))).isEqualTo(150);
        assertThat(num(JsonPath.<Number>read(json, "$.total.pageViews"))).isEqualTo(33);
        assertThat(num(JsonPath.<Number>read(json, "$.total.applications"))).isEqualTo(17 + 16 + 14 + 4);
    }

    @Test
    void funnelSeriesByWeekAndByMonthAddsUpToTheTotal() throws Exception {
        for (String g : List.of("WEEK", "MONTH")) {
            String json = ok(ownerA, stats("funnel", "granularity=" + g));
            assertThat((String) JsonPath.read(json, "$.granularity")).isEqualTo(g);
            List<Number> impressions = JsonPath.read(json, "$.series[*].numbers.impressions");
            List<Number> applications = JsonPath.read(json, "$.series[*].numbers.applications");
            assertThat(impressions.stream().mapToLong(Number::longValue).sum()).isEqualTo(150);
            assertThat(applications.stream().mapToLong(Number::longValue).sum()).isEqualTo(51);
        }
        String week = ok(ownerA, stats("funnel", null));
        for (String start : JsonPath.<List<String>>read(week, "$.series[*].bucketStart")) {
            assertThat(LocalDate.parse(start).getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
        }
        assertThat(call(ownerA, stats("funnel", "granularity=YEAR")).getResponse().getStatus()).isEqualTo(400);
    }

    // ---------------------------------------------------------------- applications

    @Test
    void applicationsByStatusAcceptanceRateReasonsAndActiveStudents() throws Exception {
        String json = ok(ownerA, stats("applications", "courseId=" + cTry));
        Map<String, Object> total = JsonPath.read(json, "$.total");
        assertThat(num(total.get("applications"))).isEqualTo(17);
        Map<String, Object> by = sub(total, "byStatus");
        assertThat(num(by.get("SUBMITTED"))).isEqualTo(3);
        assertThat(num(by.get("IN_REVIEW"))).isEqualTo(2);
        assertThat(num(by.get("TRYOUT_PENDING"))).isEqualTo(4);
        assertThat(num(by.get("ACCEPTED"))).isEqualTo(2);
        assertThat(num(by.get("REJECTED"))).isEqualTo(3);
        assertThat(num(by.get("WITHDRAWN"))).isEqualTo(1);
        assertThat(num(by.get("LEFT"))).isEqualTo(1);
        assertThat(num(by.get("REMOVED"))).isEqualTo(1);
        assertThat(num(by.get("COURSE_DELETED"))).isZero();
        assertThat(num(total.get("acceptedEver"))).isEqualTo(4);
        assertThat(dbl(total.get("acceptanceRate"))).isEqualTo(0.5714);
        Map<String, Object> reasons = sub(total, "rejectionReasons");
        assertThat(num(reasons.get("DID_NOT_ATTEND_TRYOUT"))).isEqualTo(1);
        assertThat(num(reasons.get("NONE"))).isEqualTo(1);

        Map<String, Object> r = row(json, cTry);
        assertThat(num(r.get("activeStudents"))).isEqualTo(3); // the old accepted application counts: it is a student now
        assertThat(num(r.get("capacity"))).isEqualTo(20);
        assertThat(num(r.get("left"))).isEqualTo(1);
        assertThat(num(r.get("removed"))).isZero();
        // Retention: months of the period; with 60 days the removal 35 days ago is a month of its own.
        String longer = ok(ownerA, stats("applications", "courseId=" + cTry + "&from=" + today.minusDays(59)));
        long removed = JsonPath.<List<Number>>read(longer, "$.retention[*].removed").stream().mapToLong(Number::longValue).sum();
        long left = JsonPath.<List<Number>>read(longer, "$.retention[*].left").stream().mapToLong(Number::longValue).sum();
        assertThat(removed).isEqualTo(1);
        assertThat(left).isEqualTo(1);
        YearMonth removedMonth = YearMonth.from(ago(35, 0).atZone(StatsDays.ZONE));
        List<Map<String, Object>> removedIn = JsonPath.read(longer, "$.retention[?(@.removed==1)]");
        assertThat(removedIn).hasSize(1);
        assertThat(removedIn.get(0).get("month")).isEqualTo(removedMonth.toString());
    }

    @Test
    void responseTimeIsTheAverageUntilTheFirstAnswerAndTheChatReplyTimeIsAddedForTheProvider() throws Exception {
        String json = ok(ownerA, stats("applications", "courseId=" + cTry));
        Map<String, Object> rt = JsonPath.read(json, "$.responseTime");
        assertThat(num(rt.get("answered"))).isEqualTo(13);
        assertThat(num(rt.get("awaitingFirstResponse"))).isEqualTo(3);
        assertThat(dbl(rt.get("averageHours"))).isEqualTo(2.6);
        assertThat(num(rt.get("chatConversations"))).isEqualTo(3);
        assertThat(num(rt.get("chatReplied"))).isEqualTo(2);
        assertThat(dbl(rt.get("chatAverageFirstReplyHours"))).isEqualTo(3.0);
        // A course with no answered application has no average.
        Map<String, Object> none = JsonPath.read(ok(ownerA, stats("applications", "courseId=" + cEdu)), "$.responseTime");
        assertThat(none.get("averageHours")).isNull();
    }

    @Test
    void tryoutStatsAreForSportsCoursesWithTryoutsOnly() throws Exception {
        Map<String, Object> tryout = JsonPath.read(ok(ownerA, stats("applications", null)), "$.tryout");
        assertThat(num(tryout.get("invited"))).isEqualTo(8);
        assertThat(num(tryout.get("waitingNow"))).isEqualTo(4);
        assertThat(num(tryout.get("didNotAttend"))).isEqualTo(1);
        assertThat(num(tryout.get("acceptedAfterTryout"))).isEqualTo(2);
        assertThat(num(tryout.get("rejectedAfterTryout"))).isEqualTo(1);
        for (String filter : List.of("courseId=" + cSport, "courseId=" + cMusic, "type=EDUCATION", "type=MUSIC")) {
            assertThat((Object) JsonPath.read(ok(ownerA, stats("applications", filter)), "$.tryout")).as(filter).isNull();
        }
    }

    // ---------------------------------------------------------------- who applies

    @Test
    void whoAppliesMergesSmallAgeGroupsAndHidesSmallGenderAndSupportCounts() throws Exception {
        String json = ok(ownerA, stats("who-applies", "courseId=" + cSport));
        assertThat(num(JsonPath.<Number>read(json, "$.ageDistribution.total.count"))).isEqualTo(16);
        // 7-year-olds (3) join the 11-year-olds (6); 14-year-olds (2) join the 17-year-olds (5).
        assertThat(JsonPath.<List<Number>>read(json, "$.ageDistribution.buckets[*].count").stream().map(Number::longValue)).containsExactly(9L, 7L);
        assertThat(JsonPath.<List<Number>>read(json, "$.ageDistribution.buckets[*].from").stream().map(Number::intValue)).containsExactly(6, 13);
        assertThat(JsonPath.<List<Number>>read(json, "$.ageDistribution.buckets[*].to").stream().map(Number::intValue)).containsExactly(12, 17);
        // Gender: 3 boys, 13 girls. Both are hidden, so the girls cannot be worked out as 16 minus 3.
        assertThat((Object) JsonPath.read(json, "$.genderSplit.male.count")).isNull();
        assertThat((Boolean) JsonPath.read(json, "$.genderSplit.male.suppressed")).isTrue();
        assertThat((Object) JsonPath.read(json, "$.genderSplit.female.count")).isNull();
        assertThat((Boolean) JsonPath.read(json, "$.genderSplit.female.suppressed")).isTrue();
        assertThat(num(JsonPath.<Number>read(json, "$.genderSplit.total.count"))).isEqualTo(16);
        // 3 applicants with support needs: hidden.
        assertThat((Object) JsonPath.read(json, "$.supportNeeds.withSupportNeeds.count")).isNull();
        assertThat((Boolean) JsonPath.read(json, "$.supportNeeds.withSupportNeeds.suppressed")).isTrue();
        assertThat(num(JsonPath.<Number>read(json, "$.supportNeeds.applicants.count"))).isEqualTo(16);
        assertThat((Object) JsonPath.read(json, "$.gradeDistribution")).isNull();
    }

    @Test
    void educationShowsGradesAndNoAgesAndASmallCohortIsOneHiddenGroup() throws Exception {
        String json = ok(ownerA, stats("who-applies", "type=EDUCATION"));
        assertThat((Object) JsonPath.read(json, "$.ageDistribution")).isNull();
        assertThat((Object) JsonPath.read(json, "$.genderSplit")).isNull();
        assertThat(num(JsonPath.<Number>read(json, "$.gradeDistribution.total.count"))).isEqualTo(14);
        assertThat(JsonPath.<List<Number>>read(json, "$.gradeDistribution.buckets[*].count").stream().map(Number::longValue)).containsExactly(6L, 8L);
        assertThat(JsonPath.<List<Number>>read(json, "$.gradeDistribution.buckets[*].from").stream().map(Number::intValue)).containsExactly(8, 9);
        assertThat(JsonPath.<List<Number>>read(json, "$.gradeDistribution.buckets[*].to").stream().map(Number::intValue)).containsExactly(8, 12);
        assertThat(num(JsonPath.<Number>read(json, "$.supportNeeds.withSupportNeeds.count"))).isZero();

        // Four applicants: the whole group is under 5.
        String small = ok(ownerA, stats("who-applies", "courseId=" + cMusic));
        assertThat((Boolean) JsonPath.read(small, "$.ageDistribution.total.suppressed")).isTrue();
        assertThat(JsonPath.<List<Object>>read(small, "$.ageDistribution.buckets")).hasSize(1);
        assertThat((Object) JsonPath.read(small, "$.ageDistribution.buckets[0].count")).isNull();
        assertThat((Boolean) JsonPath.read(small, "$.ageDistribution.buckets[0].suppressed")).isTrue();
        assertThat((Object) JsonPath.read(small, "$.genderSplit")).isNull();
        assertThat((Boolean) JsonPath.read(small, "$.supportNeeds.withSupportNeeds.suppressed")).isTrue();
        // A period with nobody: nothing to show.
        String empty = ok(ownerA, stats("who-applies", "courseId=" + cMusic + "&from=" + today.minusDays(400) + "&to=" + today.minusDays(300)));
        assertThat(JsonPath.<List<Object>>read(empty, "$.ageDistribution.buckets")).isEmpty();
    }

    @Test
    void noNumberUnderFiveEverAppearsInTheWhoAppliesAnswer() throws Exception {
        for (String query : List.of("", "type=SPORTS", "courseId=" + cTry, "courseId=" + cSport, "courseId=" + cMusic, "type=EDUCATION", "lessonFormat=GROUP",
                "from=" + today.minusDays(200))) {
            String json = ok(ownerA, stats("who-applies", query));
            List<Number> counts = JsonPath.read(json, "$..count");
            for (Number n : counts) {
                if (n != null) {
                    assertThat(n.longValue()).as(query + " " + json).matches(v -> v == 0 || v >= 5);
                }
            }
            // No names, ids or dates of birth anywhere.
            assertThat(json).doesNotContain("Fn").doesNotContain("Ln").doesNotContain("firstName").doesNotContain("birth").doesNotContain(applicantAccount);
        }
        // Unfiltered: the ages of the sports and music applicants only, never the Egitim ones; the buckets add up.
        String all = ok(ownerA, stats("who-applies", null));
        long total = num(JsonPath.<Number>read(all, "$.ageDistribution.total.count"));
        assertThat(total).isEqualTo(17 + 16 + 4);
        assertThat(JsonPath.<List<Number>>read(all, "$.ageDistribution.buckets[*].count").stream().mapToLong(Number::longValue).sum()).isEqualTo(total);
        assertThat(num(JsonPath.<Number>read(all, "$.gradeDistribution.total.count"))).isEqualTo(14);
    }

    // ---------------------------------------------------------------- demand

    @Test
    void demandComesFromTheProvidersDistrictsAndHidesSmallCounts() throws Exception {
        String json = ok(ownerA, stats("demand", null));
        assertThat(JsonPath.<List<Number>>read(json, "$.districts[*].id").stream().map(Number::intValue)).containsExactly(districtA);

        // Top branches: sports 77, art 20, music 3 (hidden, last).
        assertThat(JsonPath.<List<Number>>read(json, "$.topBranches[*].branchId").stream().map(Number::intValue)).containsExactly(branchSports, branchArt, branchMusic);
        assertThat(num(JsonPath.<Number>read(json, "$.topBranches[0].searches.count"))).isEqualTo(77);
        assertThat(num(JsonPath.<Number>read(json, "$.topBranches[1].searches.count"))).isEqualTo(20);
        assertThat((Object) JsonPath.read(json, "$.topBranches[2].searches.count")).isNull();
        assertThat((Boolean) JsonPath.read(json, "$.topBranches[2].searches.suppressed")).isTrue();

        // Age bands: 6-9 40, 10-12 37, 13-15 20, no age 3 (hidden). B's district and the day 100 days ago are not in it.
        Map<String, Object> bands = new java.util.HashMap<>();
        for (Map<String, Object> b : JsonPath.<List<Map<String, Object>>>read(json, "$.ageBands")) {
            bands.put((String) b.get("ageBand"), sub(b, "searches").get("count"));
        }
        assertThat(num(bands.get("AGE_6_9"))).isEqualTo(40);
        assertThat(num(bands.get("AGE_10_12"))).isEqualTo(37);
        assertThat(num(bands.get("AGE_13_15"))).isEqualTo(20);
        assertThat(bands.get("ANY")).isNull();
        assertThat(num(bands.get("UNDER_6"))).isZero();

        // Unmet demand: art (all 20 found nothing), sports (15 of 77, about 2.4 found on average), music (hidden).
        assertThat(JsonPath.<List<Number>>read(json, "$.unmetDemand[*].branchId").stream().map(Number::intValue)).containsExactly(branchArt, branchSports, branchMusic);
        assertThat(num(JsonPath.<Number>read(json, "$.unmetDemand[0].zeroResultSearches.count"))).isEqualTo(20);
        assertThat(num(JsonPath.<Number>read(json, "$.unmetDemand[1].zeroResultSearches.count"))).isEqualTo(15);
        assertThat(dbl(JsonPath.<Number>read(json, "$.unmetDemand[1].averageResults"))).isEqualTo(2.4);
        assertThat((Boolean) JsonPath.read(json, "$.unmetDemand[2].searches.suppressed")).isTrue();
        assertThat((Boolean) JsonPath.read(json, "$.unmetDemand[2].zeroResultSearches.suppressed")).isTrue();
        assertThat((Object) JsonPath.read(json, "$.unmetDemand[2].averageResults")).isNull();

        // Peak days: Monday 43, Saturday 57, the rest 0.
        List<Map<String, Object>> days = JsonPath.read(json, "$.peakDays");
        assertThat(days).hasSize(7);
        assertThat(num(sub(days.get(0), "searches").get("count"))).isEqualTo(43);
        assertThat(num(sub(days.get(5), "searches").get("count"))).isEqualTo(57);
        assertThat(num(sub(days.get(2), "searches").get("count"))).isZero();

        // Accessibility: 12 of 100 searches used a disability filter.
        assertThat(num(JsonPath.<Number>read(json, "$.accessibility.searchesWithDisabilityFilter.count"))).isEqualTo(12);
        assertThat(dbl(JsonPath.<Number>read(json, "$.accessibility.sharePercent"))).isEqualTo(12.0);
        // No grand totals anywhere.
        assertThat(json).doesNotContain("\"total\"");
    }

    @Test
    void demandOfAnotherProviderHidesItsSmallAccessibilityCountAndSharesNothingWithA() throws Exception {
        String json = ok(ownerB, "/api/v1/providers/" + providerB + "/stats/demand");
        assertThat(JsonPath.<List<Number>>read(json, "$.districts[*].id").stream().map(Number::intValue)).containsExactly(districtB);
        assertThat((Boolean) JsonPath.read(json, "$.accessibility.searchesWithDisabilityFilter.suppressed")).isTrue();
        assertThat((Object) JsonPath.read(json, "$.accessibility.sharePercent")).isNull();
        assertThat(num(JsonPath.<Number>read(json, "$.topBranches[0].searches.count"))).isEqualTo(13);
    }

    @Test
    void priceContextComparesWithOtherCoursesOfTheSameBranchAndDistrictAndHidesSmallGroups() throws Exception {
        String json = ok(ownerA, stats("demand", null));
        List<Map<String, Object>> price = JsonPath.read(json, "$.priceContext");
        assertThat(price).hasSize(2);
        Map<String, Object> sports = price.stream().filter(p -> cSport.equals(p.get("courseId"))).findFirst().orElseThrow();
        assertThat(dbl(sports.get("monthlyPrice"))).isEqualTo(200.0);
        assertThat(dbl(sports.get("averageMonthlyPrice"))).isEqualTo(300.0); // five rivals at 100 .. 500
        assertThat(num(sports.get("comparableCourses"))).isEqualTo(5);
        assertThat(sports.get("hidden")).isEqualTo(false);
        // Music: nobody else teaches it in the district, so nothing is shown.
        Map<String, Object> music = price.stream().filter(p -> cMusic.equals(p.get("courseId"))).findFirst().orElseThrow();
        assertThat(music.get("hidden")).isEqualTo(true);
        assertThat(music.get("averageMonthlyPrice")).isNull();
        assertThat(music.get("comparableCourses")).isNull();
        assertThat(json).doesNotContain("Rival");
    }

    // ---------------------------------------------------------------- scoping, periods, access

    @Test
    void aForeignCourseIdIs404OnEveryEndpointThatTakesOneAndRevealsNothing() throws Exception {
        for (String endpoint : List.of("overview", "funnel", "applications", "who-applies")) {
            for (String id : List.of(cB, UUID.randomUUID().toString())) {
                MvcResult r = call(ownerA, stats(endpoint, "courseId=" + id));
                assertThat(r.getResponse().getStatus()).as(endpoint + " " + id).isEqualTo(404);
                assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
            }
        }
        // B's own view works for B, and A's numbers do not contain B's.
        String b = ok(ownerB, "/api/v1/providers/" + providerB + "/stats/overview");
        assertThat(JsonPath.<List<String>>read(b, "$.courses[*].courseId")).containsExactly(cB);
        assertThat(num(JsonPath.<Number>read(b, "$.courses[0].applications"))).isEqualTo(12);
        assertThat(ok(ownerA, stats("overview", null))).doesNotContain(cB);
        assertThat(ok(ownerA, stats("applications", null))).doesNotContain(cB);
    }

    @Test
    void periodsHaveALimitAndABadOrderIsRefused() throws Exception {
        for (String endpoint : List.of("overview", "funnel", "applications", "who-applies", "demand")) {
            MvcResult tooLong = call(ownerA, stats(endpoint, "from=" + today.minusDays(400) + "&to=" + today));
            assertThat(tooLong.getResponse().getStatus()).as(endpoint).isEqualTo(400);
            assertThat(read(tooLong.getResponse().getContentAsString(), "$.code")).isEqualTo("PERIOD_TOO_LONG");
            MvcResult reversed = call(ownerA, stats(endpoint, "from=" + today + "&to=" + today.minusDays(1)));
            assertThat(reversed.getResponse().getStatus()).isEqualTo(400);
            assertThat(read(reversed.getResponse().getContentAsString(), "$.code")).isEqualTo("INVALID_PERIOD");
            assertThat(call(ownerA, stats(endpoint, "from=not-a-date")).getResponse().getStatus()).isEqualTo(400);
            // 400 days exactly is fine, and so is one day.
            ok(ownerA, stats(endpoint, "from=" + today.minusDays(399) + "&to=" + today));
            ok(ownerA, stats(endpoint, "from=" + today + "&to=" + today));
        }
    }

    @Test
    void onlyOwnersAndStaffOfTheProviderMayReadItsStats() throws Exception {
        for (String endpoint : List.of("overview", "funnel", "applications", "who-applies", "demand")) {
            String url = stats(endpoint, null);
            assertThat(call(ownerA, url).getResponse().getStatus()).as("owner " + endpoint).isEqualTo(200);
            assertThat(call(staffA, url).getResponse().getStatus()).as("staff " + endpoint).isEqualTo(200);
            assertThat(call(ownerB, url).getResponse().getStatus()).as("other provider " + endpoint).isEqualTo(403);
            assertThat(call(admin, url).getResponse().getStatus()).as("admin " + endpoint).isEqualTo(403);
            assertThat(call(stranger, url).getResponse().getStatus()).as("user " + endpoint).isEqualTo(403);
            assertThat(call(null, url).getResponse().getStatus()).as("no token " + endpoint).isEqualTo(401);
        }
    }
}
