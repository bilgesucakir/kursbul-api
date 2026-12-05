package com.kursbul.api.tracking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.kursbul.api.job.NightlyStatsJob;
import com.kursbul.api.service.tracking.DemandAggregationService;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.util.StatsDays;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Anonymous tracking (API step 9a, doc 22): impressions, page views, the two beacons, the search log and what it must
 * never hold, the nightly aggregation (idempotent) and the retention delete. The database is shared by all test classes,
 * so every test uses its own random tag, course ids and an age number nobody else searches for.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TrackingTest extends SearchTestBase {

    @Autowired
    private DemandAggregationService aggregation;
    @Autowired
    private Clock clock;

    private Login owner;
    private String providerId;
    private final String tag = newTag();
    private List<String> courses;
    private String draftCourse;
    private int districtId;

    @BeforeEach
    void fixture() throws Exception {
        if (owner != null) {
            return;
        }
        owner = manager();
        providerId = createProviderNamed(owner, "CLUB", tag + " Kulup");
        districtId = districtId(34, 2);
        String venue = venue(owner, providerId, districtId, 40.99, 29.03, true, true, null, "Test Sokak 1", "Hall");
        courses = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            Map<String, Object> body = courseBody("SPORTS", tag + " Kurs " + i);
            body.put("locationMode", "VENUE");
            body.put("locationId", venue);
            courses.add(publish(owner, providerId, body));
        }
        draftCourse = draft(owner, providerId, courseBody("SPORTS", tag + " Taslak"));
    }

    private LocalDate today() {
        return StatsDays.today(clock);
    }

    private int counter(String courseId, String column) {
        List<Integer> v = jdbc.queryForList("select " + column + " from course_daily_counter where course_id = ?::uuid and day = ?", Integer.class,
                courseId, today());
        return v.isEmpty() ? 0 : v.get(0);
    }

    private int logRows(int age) {
        return jdbc.queryForObject("select count(*) from search_log where age = ?", Integer.class, age);
    }

    private int logRowsWithMaxPrice(String price) {
        return jdbc.queryForObject("select count(*) from search_log where filters ->> 'maxPrice' = ?", Integer.class, price);
    }

    private int beacon(String courseId, String route, String body) throws Exception {
        MvcResult r = mvc.perform(body == null ? MockMvcRequestBuilders.post("/api/v1/courses/" + courseId + "/events/" + route)
                : postJson("/api/v1/courses/" + courseId + "/events/" + route, body)).andReturn();
        return r.getResponse().getStatus();
    }

    // ---------------------------------------------------------------- impressions and page views

    @Test
    void aSearchCountsOneImpressionForEveryReturnedCardInOneBatchAndNothingForOthers() throws Exception {
        String body = publicOk("/api/v1/courses/search?size=50&q=" + tag);
        assertThat(itemNames(body)).hasSize(3);
        for (String id : courses) {
            assertThat(counter(id, "impressions")).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("select count(*) from course_daily_counter where course_id = ?::uuid", Integer.class, draftCourse)).isZero();
        publicOk("/api/v1/courses/search?size=50&q=" + tag);
        for (String id : courses) {
            assertThat(counter(id, "impressions")).isEqualTo(2);
        }
        // Only the returned page counts: page 2 of size 2 holds one course.
        int before = counter(courses.get(0), "impressions") + counter(courses.get(1), "impressions") + counter(courses.get(2), "impressions");
        publicOk("/api/v1/courses/search?size=2&page=1&q=" + tag);
        int after = counter(courses.get(0), "impressions") + counter(courses.get(1), "impressions") + counter(courses.get(2), "impressions");
        assertThat(after - before).isEqualTo(1);
    }

    @Test
    void thePublicCoursePageCountsAPageViewAndAHiddenOneCountsNothing() throws Exception {
        String id = courses.get(1);
        publicOk("/api/v1/courses/" + id + "/public");
        publicOk("/api/v1/courses/" + id + "/public");
        assertThat(counter(id, "page_views")).isEqualTo(2);
        assertThat(status("/api/v1/courses/" + draftCourse + "/public")).isEqualTo(404);
        assertThat(status("/api/v1/courses/" + UUID.randomUUID() + "/public")).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from course_daily_counter where course_id = ?::uuid", Integer.class, draftCourse)).isZero();
        // The provider page is not counted per course (doc 22).
        int views = counter(id, "page_views");
        publicOk("/api/v1/providers/" + providerId + "/public");
        assertThat(counter(id, "page_views")).isEqualTo(views);
    }

    // ---------------------------------------------------------------- beacons

    @Test
    void beaconsWorkWithoutATokenForAPublicCourseOnly() throws Exception {
        String id = courses.get(2);
        assertThat(beacon(id, "contact-tap", "{\"kind\":\"PHONE\"}")).isEqualTo(204);
        assertThat(beacon(id, "contact-tap", "{\"kind\":\"SOCIAL\"}")).isEqualTo(204);
        assertThat(beacon(id, "apply-start", null)).isEqualTo(204);
        assertThat(counter(id, "contact_taps")).isEqualTo(2);
        assertThat(counter(id, "apply_starts")).isEqualTo(1);
        // A stale or garbage token on a public route is ignored, not a 401.
        MvcResult withToken = mvc.perform(authed(postJson("/api/v1/courses/" + id + "/events/contact-tap", "{\"kind\":\"EMAIL\"}"), "not-a-token")).andReturn();
        assertThat(withToken.getResponse().getStatus()).isEqualTo(204);
        assertThat(counter(id, "contact_taps")).isEqualTo(3);
    }

    @Test
    void beaconsForNonPublicOrUnknownCoursesAnswerLikeAMissingCourseAndCountNothing() throws Exception {
        MvcResult missing = mvc.perform(postJson("/api/v1/courses/" + UUID.randomUUID() + "/events/contact-tap", "{\"kind\":\"PHONE\"}")).andReturn();
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(missing.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        String archived = publish(owner, providerId, courseBody("SPORTS", tag + " Arsiv"));
        courseAction(owner, providerId, archived, "archive", 200);
        for (String hidden : List.of(draftCourse, archived)) {
            MvcResult r = mvc.perform(postJson("/api/v1/courses/" + hidden + "/events/contact-tap", "{\"kind\":\"PHONE\"}")).andReturn();
            assertThat(r.getResponse().getStatus()).isEqualTo(404);
            assertThat(r.getResponse().getContentAsString()).isEqualTo(missing.getResponse().getContentAsString());
            assertThat(beacon(hidden, "apply-start", null)).isEqualTo(404);
            assertThat(jdbc.queryForObject("select count(*) from course_daily_counter where course_id = ?::uuid", Integer.class, hidden)).isZero();
        }
    }

    @Test
    void beaconBodiesAreChecked() throws Exception {
        String id = courses.get(0);
        assertThat(beacon(id, "contact-tap", "{\"kind\":\"FAX\"}")).isEqualTo(400);
        assertThat(beacon(id, "contact-tap", "{}")).isEqualTo(400);
        assertThat(beacon(id, "contact-tap", "{\"kind\":\"PHONE\",\"accountId\":\"" + owner.accountId() + "\"}")).isEqualTo(400);
        assertThat(beacon(id, "contact-tap", null)).isIn(400, 415);
        assertThat(counter(id, "contact_taps")).isZero();
    }

    // ---------------------------------------------------------------- the search log

    @Test
    void aSearchWritesOneAnonymousRowWithoutTextPointOrIdentity() throws Exception {
        int branch = branchOf("SPORTS");
        String secretWord = "zzsecretword" + tag;
        publicOk("/api/v1/courses/search?q=" + secretWord + "&age=71&gender=FEMALE&districtId=" + districtId + "&branchIds=" + branch
                + "&lat=40.912345&lng=29.187654&types=SPORTS&freeTrial=true&openToDisabilities=true&neighborhoodId=" + anyNeighborhoodIn(districtId));
        assertThat(logRows(71)).isEqualTo(1);
        Map<String, Object> row = jdbc.queryForMap("select city_id, district_id, branch_ids::text as branches, gender, result_count, filters::text as filters "
                + "from search_log where age = 71");
        assertThat(row.get("district_id")).isEqualTo(districtId);
        assertThat(row.get("city_id")).isEqualTo(jdbc.queryForObject("select city_id from district where id = ?", Integer.class, districtId));
        assertThat(row.get("branches")).isEqualTo("{" + branch + "}");
        assertThat(row.get("gender")).isEqualTo("FEMALE");
        assertThat(row.get("result_count")).isEqualTo(0);
        String filters = (String) row.get("filters");
        assertThat(filters).contains("\"hadText\": true").contains("\"nearMe\": true").contains("\"freeTrial\": true")
                .contains("\"disabilityFilter\": true").contains("\"openToDisabilities\": true").contains("SPORTS");
        // No free text, no coordinates, no place ids, no paging.
        assertThat(filters).doesNotContain("zzsecretword").doesNotContain("\"q\"").doesNotContain("40.9123").doesNotContain("29.1876")
                .doesNotContain("\"lat").doesNotContain("\"lng").doesNotContain("neighborhood").doesNotContain("districtId").doesNotContain("\"page\"")
                .doesNotContain(owner.accountId());
        // The table has no place for an account or an address.
        List<String> columns = jdbc.queryForList("select column_name from information_schema.columns where table_name = 'search_log' and table_schema = current_schema()",
                String.class);
        assertThat(columns).containsExactlyInAnyOrder("id", "occurred_at", "city_id", "district_id", "branch_ids", "age", "gender", "filters", "result_count");
        List<String> counterColumns = jdbc.queryForList("select column_name from information_schema.columns where table_name = 'course_daily_counter' and table_schema = current_schema()",
                String.class);
        assertThat(counterColumns).containsExactlyInAnyOrder("course_id", "day", "impressions", "page_views", "contact_taps", "apply_starts");
    }

    @Test
    void onlyTheFirstPageIsOneSearchAndABadSearchIsNotLogged() throws Exception {
        publicOk("/api/v1/courses/search?q=" + tag + "&maxPrice=7771&size=2");
        assertThat(logRowsWithMaxPrice("7771")).isEqualTo(1);
        publicOk("/api/v1/courses/search?q=" + tag + "&maxPrice=7771&size=2&page=1");
        assertThat(logRowsWithMaxPrice("7771")).isEqualTo(1);
        // result_count is the total, not the page size.
        assertThat(jdbc.queryForObject("select result_count from search_log where filters ->> 'maxPrice' = '7771'", Integer.class)).isEqualTo(3);
        assertThat(status("/api/v1/courses/search?age=73&sort=DISTANCE")).isEqualTo(400);
        assertThat(logRows(73)).isZero();
    }

    @Test
    void theDistrictOfANearMePointComesFromTheNearestDistrictCentre() throws Exception {
        Map<String, Object> d = jdbc.queryForMap("select id, city_id, ST_Y(cast(centroid as geometry)) as lat, ST_X(cast(centroid as geometry)) as lng "
                + "from district where centroid is not null order by id limit 1 offset 40");
        publicOk("/api/v1/courses/search?q=" + tag + "&age=74&lat=" + d.get("lat") + "&lng=" + d.get("lng"));
        Map<String, Object> row = jdbc.queryForMap("select city_id, district_id from search_log where age = 74");
        assertThat(row.get("district_id")).isEqualTo(d.get("id"));
        assertThat(row.get("city_id")).isEqualTo(d.get("city_id"));
        // A point in the middle of the sea has no district within 30 km: both stay empty.
        publicOk("/api/v1/courses/search?q=" + tag + "&age=75&lat=35.0&lng=18.0");
        Map<String, Object> none = jdbc.queryForMap("select city_id, district_id from search_log where age = 75");
        assertThat(none.get("district_id")).isNull();
        assertThat(none.get("city_id")).isNull();
        // Only a city: no district.
        publicOk("/api/v1/courses/search?q=" + tag + "&age=76&cityId=" + d.get("city_id"));
        Map<String, Object> cityOnly = jdbc.queryForMap("select city_id, district_id from search_log where age = 76");
        assertThat(cityOnly.get("city_id")).isEqualTo(d.get("city_id"));
        assertThat(cityOnly.get("district_id")).isNull();
    }

    // ---------------------------------------------------------------- aggregation

    private void insertSearch(Instant at, Integer cityId, Integer districtId, String branchArray, Integer age, String gender, boolean disability, int results) {
        jdbc.update("insert into search_log (occurred_at, city_id, district_id, branch_ids, age, gender, filters, result_count) "
                + "values (?, ?, ?, cast(? as int[]), ?, ?, cast(? as jsonb), ?)", OffsetDateTime.ofInstant(at, ZoneOffset.UTC), cityId, districtId,
                branchArray, age, gender, "{\"hadText\": false, \"disabilityFilter\": " + disability + "}", results);
    }

    private List<Map<String, Object>> demandRows(LocalDate day, int district) {
        return jdbc.queryForList("select branch_id, age_band, gender, used_disability_filter, search_count, zero_result_count, avg_result_count "
                + "from demand_daily where day = ? and district_id = ? order by branch_id nulls last, age_band, gender, used_disability_filter", day, district);
    }

    @Test
    void theNightlyAggregationRollsUpADayAndRunningItAgainChangesNothing() throws Exception {
        LocalDate day = LocalDate.of(2020, 2, 10);
        int district = districtId(34, 7);
        int city = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, district);
        int branchA = branchOf("SPORTS");
        int branchB = branchOf("MUSIC");
        Instant at = day.atTime(10, 0).atZone(StatsDays.ZONE).toInstant();
        jdbc.update("delete from demand_daily where day = ?", day);
        insertSearch(at, city, district, "{" + branchA + "}", 8, "FEMALE", false, 0);
        insertSearch(at.plusSeconds(60), city, district, "{" + branchA + "}", 9, "FEMALE", false, 4);
        insertSearch(at.plusSeconds(120), city, district, "{" + branchA + "}", 8, "FEMALE", false, 2);
        insertSearch(at.plusSeconds(180), city, district, "{" + branchA + "," + branchB + "}", 15, null, true, 10);
        insertSearch(at.plusSeconds(240), city, district, null, null, "MALE", false, 30);
        insertSearch(at.plusSeconds(300), city, district, "{}", 5, null, false, 1);
        insertSearch(at.plusSeconds(360), null, null, "{" + branchA + "}", 8, null, false, 1); // no known city: left out
        // The day before and after are other days.
        insertSearch(at.minus(java.time.Duration.ofHours(12)), city, district, "{" + branchA + "}", 8, "FEMALE", false, 1);
        insertSearch(at.plus(java.time.Duration.ofHours(20)), city, district, "{" + branchA + "}", 8, "FEMALE", false, 1);

        int written = aggregation.aggregateDay(day);
        List<Map<String, Object>> first = demandRows(day, district);
        assertThat(first).hasSize(written);

        Map<String, Object> girls = pick(first, branchA, "AGE_6_9", "FEMALE", false);
        assertThat(girls.get("search_count")).isEqualTo(3);
        assertThat(girls.get("zero_result_count")).isEqualTo(1);
        assertThat(((java.math.BigDecimal) girls.get("avg_result_count")).doubleValue()).isEqualTo(2.0);
        Map<String, Object> disabilityA = pick(first, branchA, "AGE_13_15", "ALL", true);
        assertThat(disabilityA.get("search_count")).isEqualTo(1);
        assertThat(pick(first, branchB, "AGE_13_15", "ALL", true).get("search_count")).isEqualTo(1);
        Map<String, Object> noBranch = pick(first, null, "ANY", "MALE", false);
        assertThat(noBranch.get("search_count")).isEqualTo(1);
        Map<String, Object> under6 = pick(first, null, "UNDER_6", "ALL", false);
        assertThat(under6.get("search_count")).isEqualTo(1);
        assertThat(first.stream().mapToInt(r -> (Integer) r.get("search_count")).sum()).isEqualTo(3 + 1 + 1 + 1 + 1);

        // Idempotent: the same numbers again, and no new rows.
        assertThat(aggregation.aggregateDay(day)).isEqualTo(written);
        assertThat(demandRows(day, district)).isEqualTo(first);
        assertThat(aggregation.aggregateDay(day)).isEqualTo(written);
        assertThat(demandRows(day, district)).isEqualTo(first);

        // A day without raw rows is left alone (its numbers survive a late run).
        LocalDate kept = day.plusDays(5);
        jdbc.update("delete from demand_daily where day = ?", kept);
        jdbc.update("insert into demand_daily (day, city_id, district_id, branch_id, age_band, gender, used_disability_filter, search_count, zero_result_count) "
                + "values (?, ?, ?, ?, 'ANY', 'ALL', false, 9, 1)", kept, city, district, branchA);
        assertThat(aggregation.aggregateDay(kept)).isZero();
        assertThat(demandRows(kept, district)).hasSize(1);
        jdbc.update("delete from demand_daily where day in (?, ?)", day, kept);
        jdbc.update("delete from search_log where occurred_at < ?", OffsetDateTime.of(2020, 3, 1, 0, 0, 0, 0, ZoneOffset.UTC));
    }

    private static Map<String, Object> pick(List<Map<String, Object>> rows, Integer branch, String band, String gender, boolean disability) {
        return rows.stream().filter(r -> java.util.Objects.equals(r.get("branch_id"), branch) && band.equals(r.get("age_band"))
                && gender.equals(r.get("gender")) && ((Boolean) r.get("used_disability_filter")) == disability).findFirst()
                .orElseThrow(() -> new AssertionError("no row for " + branch + " " + band + " " + gender + " " + disability + " in " + rows));
    }

    // ---------------------------------------------------------------- retention and the job

    @Test
    void rawRowsOlderThanTheRetentionAreDeletedAndNewerOnesStay() throws Exception {
        Instant now = clock.instant();
        insertSearch(now.minus(java.time.Duration.ofDays(40)), null, null, null, 101, null, false, 1);
        insertSearch(now.minus(java.time.Duration.ofDays(31)), null, null, null, 101, null, false, 1);
        insertSearch(now.minus(java.time.Duration.ofDays(29)), null, null, null, 102, null, false, 1);
        insertSearch(now.minus(java.time.Duration.ofDays(1)), null, null, null, 102, null, false, 1);
        assertThat(aggregation.deleteOldSearchLog()).isGreaterThanOrEqualTo(2);
        assertThat(logRows(101)).isZero();
        assertThat(logRows(102)).isEqualTo(2);
        jdbc.update("delete from search_log where age = 102");
    }

    @Test
    void theNightlyRunAggregatesYesterdayAndTheScheduleIsOffInTests() throws Exception {
        assertThat(context.getBeanNamesForType(NightlyStatsJob.class)).isEmpty();
        LocalDate yesterday = today().minusDays(1);
        int district = districtId(34, 8);
        int city = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, district);
        int branch = branchOf("ART");
        jdbc.update("delete from demand_daily where day = ? and district_id = ?", yesterday, district);
        insertSearch(yesterday.atTime(12, 0).atZone(StatsDays.ZONE).toInstant(), city, district, "{" + branch + "}", 11, "MALE", false, 0);
        aggregation.runNightly();
        List<Map<String, Object>> rows = demandRows(yesterday, district);
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).get("age_band")).isEqualTo("AGE_10_12");
        assertThat(rows.get(0).get("zero_result_count")).isEqualTo(1);
        aggregation.runNightly();
        assertThat(demandRows(yesterday, district)).isEqualTo(rows);
        jdbc.update("delete from demand_daily where day = ? and district_id = ?", yesterday, district);
        jdbc.update("delete from search_log where age = 11 and city_id = ?", city);
    }

    @Test
    void getOnABeaconRouteNeedsAToken() throws Exception {
        assertThat(mvc.perform(get("/api/v1/courses/" + courses.get(0) + "/events/contact-tap")).andReturn().getResponse().getStatus()).isEqualTo(401);
    }
}
