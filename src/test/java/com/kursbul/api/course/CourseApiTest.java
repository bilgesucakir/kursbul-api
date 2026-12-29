package com.kursbul.api.course;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.kursbul.api.support.ProviderTestBase;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/** Courses of a provider (API step 3): type rules, validation, lifecycle, permissions, locking, activity log. */
class CourseApiTest extends ProviderTestBase {

    // ---------------------------------------------------------------- helpers

    private int branchOf(String type) {
        return jdbc.queryForObject("select b.id from branch b join branch_category c on c.id = b.category_id "
                + "where c.type = ? and b.active order by b.id limit 1", Integer.class, type);
    }

    /** A SPORTS branch that has at least two sub-branches, and those sub-branches. */
    private record BranchWithSubs(int branchId, List<Integer> subIds) {
    }

    private BranchWithSubs sportsBranchWithSubs() {
        int branchId = jdbc.queryForObject("select s.branch_id from sub_branch s join branch b on b.id = s.branch_id "
                + "join branch_category c on c.id = b.category_id where c.type = 'SPORTS' group by s.branch_id "
                + "having count(*) >= 2 order by s.branch_id limit 1", Integer.class);
        return new BranchWithSubs(branchId, jdbc.queryForList("select id from sub_branch where branch_id = ? order by id limit 2",
                Integer.class, branchId));
    }

    private static Map<String, Object> slot(int day, String start, String end) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dayOfWeek", day);
        m.put("startTime", start);
        m.put("endTime", end);
        return m;
    }

    /** A valid online course body of the given type; tests change single fields. */
    private Map<String, Object> body(String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("lessonFormat", "GROUP");
        m.put("name", "Course " + UUID.randomUUID().toString().substring(0, 8));
        m.put("branchId", branchOf(type));
        m.put("locationMode", "ONLINE");
        m.put("gender", "ALL");
        if ("EDUCATION".equals(type)) {
            m.put("gradeMin", 9);
            m.put("gradeMax", 12);
        } else {
            m.put("ageMin", 8);
            m.put("ageMax", 12);
        }
        m.put("disabilityApproach", "STANDARD");
        m.put("periodType", "ALL_YEAR");
        m.put("scheduleSlots", List.of(slot(1, "17:00", "18:30"), slot(3, "17:00", "18:30")));
        m.put("free", true);
        m.put("equipmentNeeded", false);
        m.put("hasOtherFees", false);
        return m;
    }

    private static String toJson(Object o) {
        if (o == null) {
            return "null";
        }
        if (o instanceof Map<?, ?> map) {
            List<String> parts = new ArrayList<>();
            map.forEach((k, v) -> parts.add("\"" + k + "\":" + toJson(v)));
            return "{" + String.join(",", parts) + "}";
        }
        if (o instanceof Iterable<?> it) {
            List<String> parts = new ArrayList<>();
            it.forEach(v -> parts.add(toJson(v)));
            return "[" + String.join(",", parts) + "]";
        }
        if (o instanceof Number || o instanceof Boolean) {
            return o.toString();
        }
        return "\"" + o.toString().replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static String coursesUrl(String providerId) {
        return "/api/v1/providers/" + providerId + "/courses";
    }

    private MvcResult createCourse(Login who, String providerId, Map<String, Object> body) throws Exception {
        return postAs(who, coursesUrl(providerId), toJson(body));
    }

    private String created(Login who, String providerId, Map<String, Object> body) throws Exception {
        MvcResult r = createCourse(who, providerId, body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(201);
        return r.getResponse().getContentAsString();
    }

    private void assertRejected(Login who, String providerId, Map<String, Object> body, int status, String code) throws Exception {
        MvcResult r = createCourse(who, providerId, body);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        assertThat(r.getResponse().getContentAsString()).contains(code);
    }

    private MvcResult call(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, Login who) throws Exception {
        return mvc.perform(authed(b, who.token())).andReturn();
    }

    private MvcResult putJson(Login who, String url, Map<String, Object> body) throws Exception {
        return call(put(url).contentType(MediaType.APPLICATION_JSON).content(toJson(body)), who);
    }

    private MvcResult action(Login who, String providerId, String courseId, String name) throws Exception {
        return postAs(who, coursesUrl(providerId) + "/" + courseId + "/" + name, "");
    }

    private Map<String, Object> withVersion(Map<String, Object> body, String courseJson) {
        Map<String, Object> m = new LinkedHashMap<>(body);
        m.put("version", Integer.parseInt(read(courseJson, "$.version")));
        return m;
    }

    private List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid and action like 'COURSE_%' order by id",
                String.class, providerId);
    }

    // ---------------------------------------------------------------- creating per type

    @Test
    void sportsCourseWithEverythingIsCreatedAsDraft() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = read(createLocation(owner, providerId, true), "$.id");
        BranchWithSubs b = sportsBranchWithSubs();

        Map<String, Object> m = body("SPORTS");
        m.put("branchId", b.branchId());
        m.put("subBranchIds", b.subIds());
        m.put("description", "Twice a week");
        m.put("para", true);
        m.put("locationMode", "VENUE");
        m.put("locationId", locationId);
        m.put("gender", "FEMALE");
        m.put("level", "BEGINNER");
        m.put("tryoutRequired", true);
        m.put("freeTrial", true);
        m.put("disabilityApproach", "INCLUSIVE");
        m.put("disabilityTypes", List.of("PHYSICAL", "OTHER"));
        m.put("disabilityOtherText", "Cerebral palsy");
        m.put("adaptationsText", "Sports wheelchairs available");
        m.put("companionAllowed", true);
        m.put("healthWarnings", "Not for people with heart conditions");
        m.put("healthReportRequired", true);
        m.put("periodType", "SEASONAL");
        m.put("startDate", "2027-06-15");
        m.put("endDate", "2027-08-31");
        m.put("free", false);
        m.put("priceAmount", 1500.5);
        m.put("billingPeriod", "MONTHLY");
        m.put("priceNotes", "Sibling discount");
        m.put("equipmentNeeded", true);
        m.put("equipmentProvided", true);
        m.put("equipmentBuy", true);
        m.put("equipmentDescription", "Mask and glove");
        m.put("equipmentCostNote", "about 3000 TRY");
        m.put("hasOtherFees", true);
        m.put("otherFees", List.of("Registration", "Licence", "Insurance"));
        m.put("capacity", 20);
        m.put("instructorCount", 2);
        m.put("instructorNames", "A. Coach, B. Coach");

        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(m)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.providerId").value(providerId))
                .andExpect(jsonPath("$.type").value("SPORTS"))
                .andExpect(jsonPath("$.branch.id").value(b.branchId()))
                .andExpect(jsonPath("$.subBranches.length()").value(2))
                .andExpect(jsonPath("$.locationId").value(locationId))
                .andExpect(jsonPath("$.para").value(true))
                .andExpect(jsonPath("$.gender").value("FEMALE"))
                .andExpect(jsonPath("$.tryoutRequired").value(true))
                .andExpect(jsonPath("$.healthReportRequired").value(true))
                .andExpect(jsonPath("$.disabilityTypes.length()").value(2))
                .andExpect(jsonPath("$.disabilityOtherText").value("Cerebral palsy"))
                .andExpect(jsonPath("$.periodType").value("SEASONAL"))
                .andExpect(jsonPath("$.startDate").value("2027-06-15"))
                .andExpect(jsonPath("$.sessionsPerWeek").value(2))
                .andExpect(jsonPath("$.hoursPerWeek").value(3.0))
                .andExpect(jsonPath("$.scheduleSlots[0].dayOfWeek").value(1))
                .andExpect(jsonPath("$.scheduleSlots[0].startTime").value("17:00:00"))
                .andExpect(jsonPath("$.priceAmount").value(1500.5))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.billingPeriod").value("MONTHLY"))
                .andExpect(jsonPath("$.equipmentProvided").value(true))
                .andExpect(jsonPath("$.equipmentBuy").value(true))
                .andExpect(jsonPath("$.equipmentRent").value(false))
                .andExpect(jsonPath("$.otherFees[1]").value("Licence"))
                .andExpect(jsonPath("$.capacity").value(20))
                .andExpect(jsonPath("$.acceptingApplications").value(true))
                .andExpect(jsonPath("$.publishedAt").doesNotExist());
        assertThat(jdbc.queryForObject("select count(*) from course_schedule_slot s join course c on c.id = s.course_id where c.provider_id = ?::uuid",
                Integer.class, providerId)).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from course_other_fee f join course c on c.id = f.course_id where c.provider_id = ?::uuid",
                Integer.class, providerId)).isEqualTo(3);
    }

    @Test
    void educationCourseUsesGradesAndNoAge() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(body("EDUCATION"))), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("EDUCATION"))
                .andExpect(jsonPath("$.gradeMin").value(9))
                .andExpect(jsonPath("$.gradeMax").value(12))
                .andExpect(jsonPath("$.allGradeLevels").value(false))
                .andExpect(jsonPath("$.ageMin").doesNotExist())
                .andExpect(jsonPath("$.ageMax").doesNotExist());

        // "All levels": no grades at all. University is grade 13.
        Map<String, Object> all = body("EDUCATION");
        all.remove("gradeMin");
        all.remove("gradeMax");
        all.put("allGradeLevels", true);
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(all)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.allGradeLevels").value(true))
                .andExpect(jsonPath("$.gradeMin").doesNotExist());
        Map<String, Object> uni = body("EDUCATION");
        uni.put("gradeMin", 12);
        uni.put("gradeMax", 13);
        created(owner, providerId, uni);

        Map<String, Object> withAge = body("EDUCATION");
        withAge.put("ageMin", 10);
        assertRejected(owner, providerId, withAge, 400, "AGE_NOT_FOR_EDUCATION");
        Map<String, Object> noGrades = body("EDUCATION");
        noGrades.remove("gradeMin");
        noGrades.remove("gradeMax");
        assertRejected(owner, providerId, noGrades, 400, "GRADES_REQUIRED");
        Map<String, Object> reversed = body("EDUCATION");
        reversed.put("gradeMin", 12);
        reversed.put("gradeMax", 9);
        assertRejected(owner, providerId, reversed, 400, "INVALID_GRADE_RANGE");
        Map<String, Object> tooHigh = body("EDUCATION");
        tooHigh.put("gradeMax", 14);
        assertRejected(owner, providerId, tooHigh, 400, "VALIDATION_FAILED");
        Map<String, Object> both = body("EDUCATION");
        both.put("allGradeLevels", true);
        assertRejected(owner, providerId, both, 400, "GRADES_INCONSISTENT");
    }

    @Test
    void musicCourseOnlineAndCustomBranch() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(body("MUSIC"))), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.locationMode").value("ONLINE"))
                .andExpect(jsonPath("$.gender").value("ALL"))
                .andExpect(jsonPath("$.ageMin").value(8));

        // A custom branch name still needs a type, and no branch id.
        Map<String, Object> custom = body("ART");
        custom.remove("branchId");
        custom.put("customBranchName", "  Sand art  ");
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(custom)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("ART"))
                .andExpect(jsonPath("$.branch").doesNotExist())
                .andExpect(jsonPath("$.customBranchName").value("Sand art"));
        Map<String, Object> noType = body("ART");
        noType.remove("type");
        assertRejected(owner, providerId, noType, 400, "VALIDATION_FAILED");

        Map<String, Object> neither = body("ART");
        neither.remove("branchId");
        assertRejected(owner, providerId, neither, 400, "INVALID_BRANCH");
        Map<String, Object> both = body("ART");
        both.put("customBranchName", "Sand art");
        assertRejected(owner, providerId, both, 400, "INVALID_BRANCH");
        Map<String, Object> unknown = body("ART");
        unknown.put("branchId", 999_999);
        assertRejected(owner, providerId, unknown, 400, "UNKNOWN_BRANCH");
    }

    // ---------------------------------------------------------------- type rules

    @Test
    void typeRulesAreEnforced() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        Map<String, Object> tryout = body("ART");
        tryout.put("tryoutRequired", true);
        assertRejected(owner, providerId, tryout, 400, "TRYOUT_SPORTS_ONLY");
        Map<String, Object> gender = body("MUSIC");
        gender.put("gender", "FEMALE");
        assertRejected(owner, providerId, gender, 400, "GENDER_SPORTS_ONLY");
        Map<String, Object> para = body("EDUCATION");
        para.put("para", true);
        assertRejected(owner, providerId, para, 400, "PARA_SPORTS_ONLY");
        Map<String, Object> report = body("ART");
        report.put("healthReportRequired", true);
        assertRejected(owner, providerId, report, 400, "HEALTH_REPORT_SPORTS_ONLY");
        Map<String, Object> grades = body("SPORTS");
        grades.put("gradeMin", 5);
        grades.put("gradeMax", 8);
        assertRejected(owner, providerId, grades, 400, "GRADES_EDUCATION_ONLY");
        Map<String, Object> noAge = body("SPORTS");
        noAge.remove("ageMin");
        noAge.remove("ageMax");
        assertRejected(owner, providerId, noAge, 400, "AGE_REQUIRED");
        Map<String, Object> badAge = body("SPORTS");
        badAge.put("ageMin", 15);
        badAge.put("ageMax", 10);
        assertRejected(owner, providerId, badAge, 400, "INVALID_AGE_RANGE");
        Map<String, Object> openAge = body("SPORTS");
        openAge.remove("ageMax");
        created(owner, providerId, openAge);

        // Health warnings are allowed for every type.
        Map<String, Object> warn = body("CRAFTS_HOBBIES");
        warn.put("healthWarnings", "Uses a hot glue gun");
        created(owner, providerId, warn);

        // The branch must be of the course type.
        Map<String, Object> otherType = body("ART");
        otherType.put("branchId", branchOf("MUSIC"));
        assertRejected(owner, providerId, otherType, 400, "TYPE_BRANCH_MISMATCH");

        // Sub-branches must belong to the branch.
        BranchWithSubs b = sportsBranchWithSubs();
        int otherBranch = jdbc.queryForObject("select id from branch where id <> ? and id in (select branch_id from sub_branch) order by id limit 1",
                Integer.class, b.branchId());
        int foreignSub = jdbc.queryForObject("select id from sub_branch where branch_id = ? limit 1", Integer.class, otherBranch);
        Map<String, Object> sub = body("SPORTS");
        sub.put("branchId", b.branchId());
        sub.put("subBranchIds", List.of(b.subIds().get(0), foreignSub));
        assertRejected(owner, providerId, sub, 400, "SUB_BRANCH_MISMATCH");
        Map<String, Object> ghost = body("SPORTS");
        ghost.put("branchId", b.branchId());
        ghost.put("subBranchIds", List.of(999_999));
        assertRejected(owner, providerId, ghost, 400, "SUB_BRANCH_MISMATCH");
        Map<String, Object> noBranch = body("ART");
        noBranch.remove("branchId");
        noBranch.put("customBranchName", "Sand art");
        noBranch.put("subBranchIds", List.of(foreignSub));
        assertRejected(owner, providerId, noBranch, 400, "SUB_BRANCH_MISMATCH");
    }

    @Test
    void nonSportsTypeRulesAlsoHoldInTheDatabase() throws Exception {
        // The service refuses these first; the CHECK constraints are the second line of defence.
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        String courseId = read(created(owner, providerId, body("ART")), "$.id");
        for (String sql : List.of("update course set tryout_required = true", "update course set gender = 'MALE'",
                "update course set grade_min = 3, grade_max = 4", "update course set age_min = null", "update course set is_para = true",
                "update course set health_report_required = true", "update course set is_free = false")) {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.update(sql + " where id = ?::uuid", courseId), sql);
        }
    }

    // ---------------------------------------------------------------- location

    @Test
    void locationRules() throws Exception {
        Login owner = manager();
        String clubId = read(createProvider(owner, "CLUB"), "$.id");
        String ownLocation = read(createLocation(owner, clubId, true), "$.id");
        Login other = manager();
        String otherId = read(createProvider(other, "CLUB"), "$.id");
        String foreignLocation = read(createLocation(other, otherId, true), "$.id");

        // No-address modes: only for an individual. ONLINE is fine for a club.
        for (String mode : List.of("CLIENT_HOME", "OUTDOORS", "TO_BE_AGREED")) {
            Map<String, Object> m = body("SPORTS");
            m.put("locationMode", mode);
            assertRejected(owner, clubId, m, 400, "LOCATION_MODE_NOT_ALLOWED");
        }
        created(owner, clubId, body("SPORTS")); // ONLINE

        Map<String, Object> venue = body("SPORTS");
        venue.put("locationMode", "VENUE");
        assertRejected(owner, clubId, venue, 400, "LOCATION_REQUIRED");
        venue.put("locationId", foreignLocation);
        assertRejected(owner, clubId, venue, 400, "UNKNOWN_LOCATION");
        venue.put("locationId", UUID.randomUUID().toString());
        assertRejected(owner, clubId, venue, 400, "UNKNOWN_LOCATION");
        venue.put("locationId", ownLocation);
        created(owner, clubId, venue);
        Map<String, Object> online = body("SPORTS");
        online.put("locationId", ownLocation);
        assertRejected(owner, clubId, online, 400, "LOCATION_MODE_MISMATCH");

        // An individual may teach at the client's home, outdoors or by arrangement.
        Login solo = manager();
        String soloId = read(createProvider(solo, "INDIVIDUAL"), "$.id");
        for (String mode : List.of("CLIENT_HOME", "OUTDOORS", "TO_BE_AGREED", "ONLINE")) {
            Map<String, Object> m = body("MUSIC");
            m.put("locationMode", mode);
            mvc.perform(authed(postJson(coursesUrl(soloId), toJson(m)), solo.token()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.locationMode").value(mode))
                    .andExpect(jsonPath("$.locationId").doesNotExist());
        }
    }

    // ---------------------------------------------------------------- schedule, period, price, equipment, fees

    @Test
    void scheduleRulesAndDerivedNumbers() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        Map<String, Object> three = body("ART");
        three.put("scheduleSlots", List.of(slot(5, "10:00", "11:00"), slot(2, "17:00", "18:30"), slot(2, "19:00", "20:00")));
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(three)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionsPerWeek").value(3))
                .andExpect(jsonPath("$.hoursPerWeek").value(3.5))
                // sorted by day, then start
                .andExpect(jsonPath("$.scheduleSlots[0].dayOfWeek").value(2))
                .andExpect(jsonPath("$.scheduleSlots[2].dayOfWeek").value(5));

        Map<String, Object> none = body("ART");
        none.put("scheduleSlots", List.of());
        assertRejected(owner, providerId, none, 400, "VALIDATION_FAILED");
        Map<String, Object> missing = body("ART");
        missing.remove("scheduleSlots");
        assertRejected(owner, providerId, missing, 400, "VALIDATION_FAILED");
        Map<String, Object> reversed = body("ART");
        reversed.put("scheduleSlots", List.of(slot(1, "18:00", "17:00")));
        assertRejected(owner, providerId, reversed, 400, "INVALID_SCHEDULE");
        Map<String, Object> empty = body("ART");
        empty.put("scheduleSlots", List.of(slot(1, "18:00", "18:00")));
        assertRejected(owner, providerId, empty, 400, "INVALID_SCHEDULE");
        Map<String, Object> day = body("ART");
        day.put("scheduleSlots", List.of(slot(8, "17:00", "18:00")));
        assertRejected(owner, providerId, day, 400, "VALIDATION_FAILED");
        Map<String, Object> overlap = body("ART");
        overlap.put("scheduleSlots", List.of(slot(1, "17:00", "18:30"), slot(1, "18:00", "19:00")));
        assertRejected(owner, providerId, overlap, 400, "SCHEDULE_OVERLAP");
        // Back to back is fine.
        Map<String, Object> touching = body("ART");
        touching.put("scheduleSlots", List.of(slot(1, "17:00", "18:00"), slot(1, "18:00", "19:00")));
        created(owner, providerId, touching);

        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            many.add(slot(i % 7 + 1, i < 7 ? "08:00" : i < 14 ? "10:00" : "12:00", i < 7 ? "09:00" : i < 14 ? "11:00" : "13:00"));
        }
        Map<String, Object> max = body("ART");
        max.put("scheduleSlots", many);
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(max)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionsPerWeek").value(21))
                .andExpect(jsonPath("$.hoursPerWeek").value(21.0));
        many.add(slot(1, "14:00", "15:00"));
        assertRejected(owner, providerId, max, 400, "VALIDATION_FAILED");
    }

    @Test
    void periodRules() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        for (String period : List.of("SEASONAL", "FIXED_DURATION")) {
            Map<String, Object> m = body("ART");
            m.put("periodType", period);
            assertRejected(owner, providerId, m, 400, "PERIOD_DATES_REQUIRED");
            m.put("startDate", "2027-07-01");
            assertRejected(owner, providerId, m, 400, "PERIOD_DATES_REQUIRED");
            m.put("endDate", "2027-06-30");
            assertRejected(owner, providerId, m, 400, "INVALID_DATE_RANGE");
            m.put("endDate", "2027-07-01");
            created(owner, providerId, m);
        }
        Map<String, Object> allYear = body("ART");
        allYear.put("startDate", "2027-07-01");
        assertRejected(owner, providerId, allYear, 400, "PERIOD_DATES_NOT_ALLOWED");
    }

    @Test
    void priceRules() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        Map<String, Object> freeWithPrice = body("ART");
        freeWithPrice.put("priceAmount", 100);
        assertRejected(owner, providerId, freeWithPrice, 400, "PRICE_INCONSISTENT");
        Map<String, Object> freeWithBilling = body("ART");
        freeWithBilling.put("billingPeriod", "MONTHLY");
        assertRejected(owner, providerId, freeWithBilling, 400, "PRICE_INCONSISTENT");

        Map<String, Object> paid = body("ART");
        paid.put("free", false);
        assertRejected(owner, providerId, paid, 400, "PRICE_REQUIRED");
        paid.put("priceAmount", 0);
        assertRejected(owner, providerId, paid, 400, "PRICE_REQUIRED");
        paid.put("priceAmount", -5);
        assertRejected(owner, providerId, paid, 400, "PRICE_REQUIRED");
        paid.put("priceAmount", 250);
        assertRejected(owner, providerId, paid, 400, "BILLING_PERIOD_REQUIRED");
        paid.put("billingPeriod", "PER_SESSION");
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(paid)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.free").value(false))
                .andExpect(jsonPath("$.currency").value("TRY"))
                .andExpect(jsonPath("$.billingPeriod").value("PER_SESSION"));
        paid.put("currency", "TRY");
        created(owner, providerId, paid);
        paid.put("currency", "USD");
        assertRejected(owner, providerId, paid, 400, "UNSUPPORTED_CURRENCY");
        paid.put("currency", "TRY");
        paid.put("priceAmount", 1.234);
        assertRejected(owner, providerId, paid, 400, "VALIDATION_FAILED");
        for (Object tooLarge : new Object[] {1_000_000_000, 1_000_000.01}) {
            paid.put("priceAmount", tooLarge);
            assertRejected(owner, providerId, paid, 400, "VALIDATION_FAILED");
        }
        paid.put("priceAmount", 1_000_000);
        created(owner, providerId, paid);

        for (int count : new int[] {0, -1, 201}) {
            paid.put("instructorCount", count);
            assertRejected(owner, providerId, paid, 400, "VALIDATION_FAILED");
        }
        paid.put("instructorCount", null);
        created(owner, providerId, paid);
    }

    @Test
    void equipmentAndOtherFeesRules() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        Map<String, Object> noNeedButDetails = body("ART");
        noNeedButDetails.put("equipmentProvided", true);
        assertRejected(owner, providerId, noNeedButDetails, 400, "EQUIPMENT_INCONSISTENT");
        Map<String, Object> notAnswered = body("ART");
        notAnswered.remove("equipmentNeeded");
        assertRejected(owner, providerId, notAnswered, 400, "VALIDATION_FAILED");
        Map<String, Object> noMethod = body("ART");
        noMethod.put("equipmentNeeded", true);
        assertRejected(owner, providerId, noMethod, 400, "EQUIPMENT_METHOD_REQUIRED");
        Map<String, Object> noDescription = body("ART");
        noDescription.put("equipmentNeeded", true);
        noDescription.put("equipmentRent", true);
        assertRejected(owner, providerId, noDescription, 400, "EQUIPMENT_DESCRIPTION_REQUIRED");
        noDescription.put("equipmentDescription", "Easel");
        created(owner, providerId, noDescription);
        Map<String, Object> provided = body("ART");
        provided.put("equipmentNeeded", true);
        provided.put("equipmentProvided", true);
        created(owner, providerId, provided);

        Map<String, Object> feesMissing = body("ART");
        feesMissing.put("hasOtherFees", true);
        assertRejected(owner, providerId, feesMissing, 400, "OTHER_FEES_REQUIRED");
        feesMissing.put("otherFees", List.of("  "));
        assertRejected(owner, providerId, feesMissing, 400, "VALIDATION_FAILED");
        Map<String, Object> feesNotAnswered = body("ART");
        feesNotAnswered.remove("hasOtherFees");
        assertRejected(owner, providerId, feesNotAnswered, 400, "VALIDATION_FAILED");
        Map<String, Object> feesButNo = body("ART");
        feesButNo.put("otherFees", List.of("Registration"));
        assertRejected(owner, providerId, feesButNo, 400, "OTHER_FEES_INCONSISTENT");
        Map<String, Object> fees = body("ART");
        fees.put("hasOtherFees", true);
        fees.put("otherFees", List.of("Registration", "Exam fee"));
        mvc.perform(authed(postJson(coursesUrl(providerId), toJson(fees)), owner.token()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasOtherFees").value(true))
                .andExpect(jsonPath("$.otherFees.length()").value(2));
    }

    @Test
    void disabilityAndCapacityRules() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");

        Map<String, Object> inclusive = body("ART");
        inclusive.put("disabilityApproach", "INCLUSIVE");
        assertRejected(owner, providerId, inclusive, 400, "DISABILITY_TYPES_REQUIRED");
        inclusive.put("disabilityTypes", List.of("VISUAL", "OTHER"));
        assertRejected(owner, providerId, inclusive, 400, "DISABILITY_OTHER_TEXT_REQUIRED");
        inclusive.put("disabilityOtherText", "Dyslexia");
        created(owner, providerId, inclusive);
        Map<String, Object> standardWithTypes = body("ART");
        standardWithTypes.put("disabilityTypes", List.of("VISUAL"));
        assertRejected(owner, providerId, standardWithTypes, 400, "DISABILITY_INFO_INCONSISTENT");
        Map<String, Object> textWithoutOther = body("ART");
        textWithoutOther.put("disabilityApproach", "DISABILITY_SPECIFIC");
        textWithoutOther.put("disabilityTypes", List.of("HEARING"));
        textWithoutOther.put("disabilityOtherText", "x");
        assertRejected(owner, providerId, textWithoutOther, 400, "DISABILITY_INFO_INCONSISTENT");

        Map<String, Object> capacity = body("ART");
        capacity.put("capacity", 0);
        assertRejected(owner, providerId, capacity, 400, "VALIDATION_FAILED");
        capacity.put("capacity", 1);
        created(owner, providerId, capacity);

        // The server decides ids, status and the accepting switch: unknown fields are refused.
        Map<String, Object> forged = body("ART");
        forged.put("status", "PUBLISHED");
        assertRejected(owner, providerId, forged, 400, "INVALID_REQUEST");
        Map<String, Object> forgedProvider = body("ART");
        forgedProvider.put("providerId", UUID.randomUUID().toString());
        assertRejected(owner, providerId, forgedProvider, 400, "INVALID_REQUEST");
    }

    // ---------------------------------------------------------------- lifecycle

    @Test
    void publishNeedsACompleteProviderThenWorksAndUnpublishAndArchive() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String courseId = read(created(owner, providerId, body("SPORTS")), "$.id");

        MvcResult blocked = action(owner, providerId, courseId, "publish");
        assertThat(blocked.getResponse().getStatus()).isEqualTo(409);
        assertThat(blocked.getResponse().getContentAsString()).contains("PROVIDER_INCOMPLETE", "PRIMARY_LOCATION");
        assertThat(jdbc.queryForObject("select status from course where id = ?::uuid", String.class, courseId)).isEqualTo("DRAFT");

        createLocation(owner, providerId, true);
        mvc.perform(authed(postJson(coursesUrl(providerId) + "/" + courseId + "/publish", ""), owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.publishedAt").isNotEmpty());
        assertThat(action(owner, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(409);

        // A published course can still be edited and stays published.
        String json = call(get(coursesUrl(providerId) + "/" + courseId), owner).getResponse().getContentAsString();
        Map<String, Object> edit = withVersion(body("SPORTS"), json);
        edit.put("name", "Renamed");
        MvcResult edited = putJson(owner, coursesUrl(providerId) + "/" + courseId, edit);
        assertThat(edited.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(edited.getResponse().getContentAsString(), "$.status")).isEqualTo("PUBLISHED");

        mvc.perform(authed(postJson(coursesUrl(providerId) + "/" + courseId + "/unpublish", ""), owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.publishedAt").doesNotExist());
        assertThat(action(owner, providerId, courseId, "unpublish").getResponse().getStatus()).isEqualTo(409);

        mvc.perform(authed(postJson(coursesUrl(providerId) + "/" + courseId + "/archive", ""), owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.acceptingApplications").value(false));
        assertThat(action(owner, providerId, courseId, "archive").getResponse().getStatus()).isEqualTo(409);
        assertThat(action(owner, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(409);
        assertThat(action(owner, providerId, courseId, "unpublish").getResponse().getStatus()).isEqualTo(409);

        // An archived course cannot be edited or switched on, but it can be duplicated into a new draft.
        String archived = call(get(coursesUrl(providerId) + "/" + courseId), owner).getResponse().getContentAsString();
        MvcResult noEdit = putJson(owner, coursesUrl(providerId) + "/" + courseId, withVersion(body("SPORTS"), archived));
        assertThat(noEdit.getResponse().getStatus()).isEqualTo(409);
        assertThat(noEdit.getResponse().getContentAsString()).contains("COURSE_ARCHIVED");
        assertThat(putJson(owner, coursesUrl(providerId) + "/" + courseId + "/accepting-applications",
                Map.of("accepting", true, "version", Integer.parseInt(read(archived, "$.version")))).getResponse().getStatus()).isEqualTo(409);
        assertThat(action(owner, providerId, courseId, "duplicate").getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void publishIsRefusedForANoAddressModeAfterTheProviderBecameAClub() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "INDIVIDUAL"), "$.id");
        Map<String, Object> m = body("MUSIC");
        m.put("locationMode", "CLIENT_HOME");
        String courseId = read(created(owner, providerId, m), "$.id");
        createLocation(owner, providerId, true);
        jdbc.update("update provider set provider_type = 'CLUB' where id = ?::uuid", providerId);
        MvcResult r = action(owner, providerId, courseId, "publish");
        assertThat(r.getResponse().getStatus()).isEqualTo(400);
        assertThat(r.getResponse().getContentAsString()).contains("LOCATION_MODE_NOT_ALLOWED");
    }

    @Test
    void individualProviderIsCompleteWithAServiceArea() throws Exception {
        Login solo = manager();
        String providerId = read(createProvider(solo, "INDIVIDUAL"), "$.id");
        String courseId = read(created(solo, providerId, body("MUSIC")), "$.id");
        assertThat(action(solo, providerId, courseId, "publish").getResponse().getContentAsString())
                .contains("PROVIDER_INCOMPLETE", "PRIMARY_LOCATION_OR_SERVICE_AREA");
        mvc.perform(authed(put("/api/v1/providers/" + providerId + "/service-areas").contentType(MediaType.APPLICATION_JSON)
                .content("{\"districtIds\":[" + districtId(34, 0) + "]}"), solo.token())).andExpect(status().isOk());
        assertThat(action(solo, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void duplicateCopiesTheCourseIntoANewDraft() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        createLocation(owner, providerId, true);
        BranchWithSubs b = sportsBranchWithSubs();
        Map<String, Object> m = body("SPORTS");
        m.put("name", "Volleyball 8-12");
        m.put("branchId", b.branchId());
        m.put("subBranchIds", b.subIds());
        m.put("disabilityApproach", "DISABILITY_SPECIFIC");
        m.put("disabilityTypes", List.of("HEARING"));
        m.put("hasOtherFees", true);
        m.put("otherFees", List.of("Licence"));
        m.put("capacity", 12);
        String source = created(owner, providerId, m);
        String sourceId = read(source, "$.id");
        assertThat(action(owner, providerId, sourceId, "publish").getResponse().getStatus()).isEqualTo(200);

        MvcResult r = action(owner, providerId, sourceId, "duplicate");
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String copy = r.getResponse().getContentAsString();
        assertThat(read(copy, "$.id")).isNotEqualTo(sourceId);
        assertThat(read(copy, "$.name")).isEqualTo("Volleyball 8-12 (kopya)");
        assertThat(read(copy, "$.status")).isEqualTo("DRAFT");
        assertThat(read(copy, "$.version")).isEqualTo("0");
        assertThat(read(copy, "$.publishedAt")).isEqualTo("null");
        assertThat(read(copy, "$.subBranches.length()")).isEqualTo("2");
        assertThat(read(copy, "$.disabilityTypes[0]")).isEqualTo("HEARING");
        assertThat(read(copy, "$.otherFees[0]")).isEqualTo("Licence");
        assertThat(read(copy, "$.scheduleSlots.length()")).isEqualTo("2");
        assertThat(read(copy, "$.capacity")).isEqualTo("12");
        // The source is untouched.
        assertThat(read(call(get(coursesUrl(providerId) + "/" + sourceId), owner).getResponse().getContentAsString(), "$.status"))
                .isEqualTo("PUBLISHED");

        // A very long name is cut so that the copy still fits.
        String longName = "N".repeat(150);
        Map<String, Object> longOne = body("SPORTS");
        longOne.put("name", longName);
        String longId = read(created(owner, providerId, longOne), "$.id");
        String longCopy = action(owner, providerId, longId, "duplicate").getResponse().getContentAsString();
        assertThat(read(longCopy, "$.name")).hasSize(150).endsWith(" (kopya)");
    }

    @Test
    void acceptingApplicationsSwitchAndOptimisticLocking() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        String course = created(owner, providerId, body("ART"));
        String courseId = read(course, "$.id");
        String url = coursesUrl(providerId) + "/" + courseId;

        MvcResult off = putJson(owner, url + "/accepting-applications", Map.of("accepting", false, "version", 0));
        assertThat(off.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(off.getResponse().getContentAsString(), "$.acceptingApplications")).isEqualTo("false");
        assertThat(read(off.getResponse().getContentAsString(), "$.version")).isEqualTo("1");
        // Stale and missing versions.
        MvcResult stale = putJson(owner, url + "/accepting-applications", Map.of("accepting", true, "version", 0));
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        assertThat(stale.getResponse().getContentAsString()).contains("STALE_VERSION");
        MvcResult noVersion = putJson(owner, url + "/accepting-applications", Map.of("accepting", true));
        assertThat(noVersion.getResponse().getStatus()).isEqualTo(400);
        assertThat(noVersion.getResponse().getContentAsString()).contains("VERSION_REQUIRED");
        assertThat(putJson(owner, url + "/accepting-applications", Map.of("version", 1)).getResponse().getStatus()).isEqualTo(400);

        // PUT: the second writer with the old version loses; success bumps the version; the switch survives an update.
        String current = call(get(url), owner).getResponse().getContentAsString();
        Map<String, Object> first = withVersion(body("ART"), current);
        first.put("name", "First writer");
        MvcResult ok = putJson(owner, url, first);
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(ok.getResponse().getContentAsString(), "$.version")).isEqualTo("2");
        assertThat(read(ok.getResponse().getContentAsString(), "$.acceptingApplications")).isEqualTo("false");
        Map<String, Object> second = withVersion(body("ART"), current);
        second.put("name", "Second writer");
        MvcResult lost = putJson(owner, url, second);
        assertThat(lost.getResponse().getStatus()).isEqualTo(409);
        assertThat(lost.getResponse().getContentAsString()).contains("STALE_VERSION");
        assertThat(jdbc.queryForObject("select name from course where id = ?::uuid", String.class, courseId)).isEqualTo("First writer");
        Map<String, Object> noVer = body("ART");
        MvcResult missing = putJson(owner, url, noVer);
        assertThat(missing.getResponse().getContentAsString()).contains("VERSION_REQUIRED");
        // Changing only a child (the schedule) still bumps the version.
        String after = call(get(url), owner).getResponse().getContentAsString();
        Map<String, Object> schedule = withVersion(body("ART"), after);
        schedule.put("name", "First writer");
        schedule.put("scheduleSlots", List.of(slot(4, "09:00", "10:00")));
        MvcResult bumped = putJson(owner, url, schedule);
        assertThat(read(bumped.getResponse().getContentAsString(), "$.version")).isEqualTo("3");
        assertThat(read(bumped.getResponse().getContentAsString(), "$.sessionsPerWeek")).isEqualTo("1");
    }

    @Test
    void updateReplacesChildrenAndValidatesAgain() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        BranchWithSubs b = sportsBranchWithSubs();
        Map<String, Object> m = body("SPORTS");
        m.put("branchId", b.branchId());
        m.put("subBranchIds", b.subIds());
        m.put("hasOtherFees", true);
        m.put("otherFees", List.of("A", "B"));
        m.put("disabilityApproach", "INCLUSIVE");
        m.put("disabilityTypes", List.of("PHYSICAL", "VISUAL"));
        String course = created(owner, providerId, m);
        String url = coursesUrl(providerId) + "/" + read(course, "$.id");

        Map<String, Object> next = withVersion(body("SPORTS"), course);
        next.put("branchId", b.branchId());
        next.put("subBranchIds", List.of(b.subIds().get(1)));
        next.put("disabilityApproach", "INCLUSIVE");
        next.put("disabilityTypes", List.of("VISUAL", "HEARING"));
        MvcResult r = putJson(owner, url, next);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        String json = r.getResponse().getContentAsString();
        assertThat(read(json, "$.subBranches.length()")).isEqualTo("1");
        assertThat(read(json, "$.disabilityTypes.length()")).isEqualTo("2");
        assertThat(read(json, "$.otherFees.length()")).isEqualTo("0");
        assertThat(read(json, "$.hasOtherFees")).isEqualTo("false");

        // Type change to EDUCATION needs grades: the rules apply to updates too.
        Map<String, Object> bad = withVersion(body("EDUCATION"), json);
        bad.put("ageMin", 9);
        assertThat(putJson(owner, url, bad).getResponse().getContentAsString()).contains("AGE_NOT_FOR_EDUCATION");
        Map<String, Object> education = withVersion(body("EDUCATION"), json);
        MvcResult changed = putJson(owner, url, education);
        assertThat(changed.getResponse().getStatus()).isEqualTo(200);
        assertThat(read(changed.getResponse().getContentAsString(), "$.type")).isEqualTo("EDUCATION");
        assertThat(read(changed.getResponse().getContentAsString(), "$.subBranches.length()")).isEqualTo("0");
    }

    // ---------------------------------------------------------------- list

    @Test
    void listFiltersPagesAndSortsByLastChange() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        String art1 = read(created(owner, providerId, body("ART")), "$.id");
        String music = read(created(owner, providerId, body("MUSIC")), "$.id");
        String art2 = read(created(owner, providerId, body("ART")), "$.id");
        createLocation(owner, providerId, true);
        assertThat(action(owner, providerId, music, "publish").getResponse().getStatus()).isEqualTo(200);
        // A course of another provider never shows up.
        Login other = manager();
        String otherId = read(createProvider(other, "SCHOOL"), "$.id");
        created(other, otherId, body("ART"));

        String url = coursesUrl(providerId);
        mvc.perform(authed(get(url), owner.token()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.items[0].id").value(music)) // changed last (published)
                .andExpect(jsonPath("$.items[1].id").value(art2))
                .andExpect(jsonPath("$.items[2].id").value(art1))
                .andExpect(jsonPath("$.items[0].branch.nameTr").isNotEmpty());
        mvc.perform(authed(get(url).param("status", "DRAFT"), owner.token()))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(authed(get(url).param("type", "MUSIC"), owner.token()))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].id").value(music));
        mvc.perform(authed(get(url).param("status", "ARCHIVED"), owner.token()))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(authed(get(url).param("size", "2").param("page", "1"), owner.token()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.items[0].id").value(art1));
        for (String bad : List.of("size=101", "size=0", "page=-1", "status=NOPE", "type=NOPE")) {
            assertThat(call(get(url + "?" + bad), owner).getResponse().getStatus()).as(bad).isEqualTo(400);
        }
    }

    // ---------------------------------------------------------------- permissions

    @Test
    void staffManagesCoursesButStrangersAreRefused() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        createLocation(owner, providerId, true);
        Login staff = manager();
        addMember(providerId, staff.accountId(), "STAFF");
        Login stranger = manager();
        String strangerProvider = read(createProvider(stranger, "SCHOOL"), "$.id");
        Login user = plainUser();
        Login admin = admin();

        // Staff: create, read, edit, publish, unpublish, duplicate, switch, archive, delete.
        String course = created(staff, providerId, body("ART"));
        String courseId = read(course, "$.id");
        String url = coursesUrl(providerId) + "/" + courseId;
        assertThat(call(get(url), staff).getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> edit = withVersion(body("ART"), course);
        edit.put("name", "By staff");
        assertThat(putJson(staff, url, edit).getResponse().getStatus()).isEqualTo(200);
        assertThat(action(staff, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(200);
        assertThat(action(staff, providerId, courseId, "unpublish").getResponse().getStatus()).isEqualTo(200);
        String copyId = read(action(staff, providerId, courseId, "duplicate").getResponse().getContentAsString(), "$.id");
        assertThat(call(delete(coursesUrl(providerId) + "/" + copyId), staff).getResponse().getStatus()).isEqualTo(204);
        assertThat(action(staff, providerId, courseId, "archive").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(delete(url), staff).getResponse().getStatus()).isEqualTo(204);
        assertThat(jdbc.queryForObject("select count(*) from course where provider_id = ?::uuid", Integer.class, providerId)).isZero();

        // Admin reads and edits.
        String other = read(created(owner, providerId, body("ART")), "$.id");
        assertThat(call(get(coursesUrl(providerId)), admin).getResponse().getStatus()).isEqualTo(200);
        assertThat(call(get(coursesUrl(providerId) + "/" + other), admin).getResponse().getStatus()).isEqualTo(200);
        assertThat(action(admin, providerId, other, "publish").getResponse().getStatus()).isEqualTo(200);

        // Everybody else: 403 everywhere, also for random ids (no probing). Only an admin gets 404 for a missing provider.
        String ghostProvider = UUID.randomUUID().toString();
        String ghostCourse = UUID.randomUUID().toString();
        for (Login who : List.of(stranger, user)) {
            assertThat(call(get(coursesUrl(providerId)), who).getResponse().getStatus()).isEqualTo(403);
            assertThat(createCourse(who, providerId, body("ART")).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(get(coursesUrl(providerId) + "/" + other), who).getResponse().getStatus()).isEqualTo(403);
            assertThat(putJson(who, coursesUrl(providerId) + "/" + other, withVersion(body("ART"), course)).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(delete(coursesUrl(providerId) + "/" + other), who).getResponse().getStatus()).isEqualTo(403);
            for (String a : List.of("publish", "unpublish", "archive", "duplicate")) {
                assertThat(action(who, providerId, other, a).getResponse().getStatus()).as(a).isEqualTo(403);
            }
            assertThat(putJson(who, coursesUrl(providerId) + "/" + other + "/accepting-applications",
                    Map.of("accepting", false, "version", 0)).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(get(coursesUrl(ghostProvider)), who).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(get(coursesUrl(providerId) + "/" + ghostCourse), who).getResponse().getStatus()).isEqualTo(403);
        }
        assertThat(call(get(coursesUrl(ghostProvider)), admin).getResponse().getStatus()).isEqualTo(404);
        // No token at all.
        assertThat(mvc.perform(get(coursesUrl(providerId))).andReturn().getResponse().getStatus()).isEqualTo(401);

        // A course id of another provider under my own provider id is a 404, never data.
        String foreignCourse = read(created(stranger, strangerProvider, body("ART")), "$.id");
        String foreignUrl = coursesUrl(providerId) + "/" + foreignCourse;
        assertThat(call(get(foreignUrl), owner).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(get(foreignUrl), owner).getResponse().getContentAsString()).contains("COURSE_NOT_FOUND");
        assertThat(putJson(owner, foreignUrl, withVersion(body("ART"), course)).getResponse().getStatus()).isEqualTo(404);
        assertThat(call(delete(foreignUrl), owner).getResponse().getStatus()).isEqualTo(404);
        for (String a : List.of("publish", "unpublish", "archive", "duplicate")) {
            assertThat(action(owner, providerId, foreignCourse, a).getResponse().getStatus()).as(a).isEqualTo(404);
        }
        assertThat(putJson(owner, foreignUrl + "/accepting-applications", Map.of("accepting", false, "version", 0))
                .getResponse().getStatus()).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from course where id = ?::uuid", Integer.class, foreignCourse)).isEqualTo(1);
    }

    // ---------------------------------------------------------------- deleting

    @Test
    void courseWithApplicationsCannotBeDeleted() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        String courseId = read(created(owner, providerId, body("ART")), "$.id");
        Login applicant = plainUser();
        jdbc.update("insert into application (id, course_id, course_name_snapshot, provider_name_snapshot, account_id, status, "
                + "applicant_first_name, applicant_last_name, applicant_birth_date, applicant_gender, relationship) "
                + "values (gen_random_uuid(), ?::uuid, 'c', 'p', ?::uuid, 'SUBMITTED', 'A', 'B', '2015-01-01', 'FEMALE', 'CHILD')",
                courseId, applicant.accountId());
        MvcResult r = call(delete(coursesUrl(providerId) + "/" + courseId), owner);
        assertThat(r.getResponse().getStatus()).isEqualTo(409);
        assertThat(r.getResponse().getContentAsString()).contains("COURSE_HAS_APPLICATIONS");
        assertThat(jdbc.queryForObject("select count(*) from course where id = ?::uuid", Integer.class, courseId)).isEqualTo(1);
        // Archiving is the way out.
        assertThat(action(owner, providerId, courseId, "archive").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void deletingACourseRemovesItsChildren() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "SCHOOL"), "$.id");
        BranchWithSubs b = sportsBranchWithSubs();
        Map<String, Object> m = body("SPORTS");
        m.put("branchId", b.branchId());
        m.put("subBranchIds", b.subIds());
        m.put("hasOtherFees", true);
        m.put("otherFees", List.of("A"));
        m.put("disabilityApproach", "INCLUSIVE");
        m.put("disabilityTypes", List.of("VISUAL"));
        String courseId = read(created(owner, providerId, m), "$.id");
        assertThat(call(delete(coursesUrl(providerId) + "/" + courseId), owner).getResponse().getStatus()).isEqualTo(204);
        for (String table : List.of("course_sub_branch", "course_disability_type", "course_schedule_slot", "course_other_fee")) {
            assertThat(jdbc.queryForObject("select count(*) from " + table + " where course_id = ?::uuid", Integer.class, courseId))
                    .as(table).isZero();
        }
        assertThat(call(get(coursesUrl(providerId) + "/" + courseId), owner).getResponse().getStatus()).isEqualTo(404);
    }

    // ---------------------------------------------------------------- location in use

    @Test
    void aLocationUsedByACourseCannotBeDeletedUntilTheCourseIsArchived() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        String locationId = read(createLocation(owner, providerId, true), "$.id");
        String otherLocationId = read(createLocation(owner, providerId, false), "$.id");
        Map<String, Object> m = body("SPORTS");
        m.put("locationMode", "VENUE");
        m.put("locationId", locationId);
        String courseId = read(created(owner, providerId, m), "$.id");
        String locUrl = "/api/v1/providers/" + providerId + "/locations/";

        MvcResult blocked = call(delete(locUrl + locationId), owner);
        assertThat(blocked.getResponse().getStatus()).isEqualTo(409);
        assertThat(blocked.getResponse().getContentAsString()).contains("LOCATION_IN_USE");
        assertThat(jdbc.queryForObject("select count(*) from location where id = ?::uuid", Integer.class, locationId)).isEqualTo(1);
        // An unused location can still be deleted.
        assertThat(call(delete(locUrl + otherLocationId), owner).getResponse().getStatus()).isEqualTo(204);

        // Published or draft: both block. After archiving, history does not block; the course becomes "to be agreed".
        assertThat(action(owner, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(delete(locUrl + locationId), owner).getResponse().getStatus()).isEqualTo(409);
        assertThat(action(owner, providerId, courseId, "archive").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(delete(locUrl + locationId), owner).getResponse().getStatus()).isEqualTo(204);
        String archived = call(get(coursesUrl(providerId) + "/" + courseId), owner).getResponse().getContentAsString();
        assertThat(read(archived, "$.locationMode")).isEqualTo("TO_BE_AGREED");
        assertThat(read(archived, "$.locationId")).isEqualTo("null");
    }

    // ---------------------------------------------------------------- activity log

    @Test
    void everyChangeIsLoggedWithoutValues() throws Exception {
        Login owner = manager();
        String providerId = read(createProvider(owner, "CLUB"), "$.id");
        createLocation(owner, providerId, true);
        Map<String, Object> m = body("SPORTS");
        m.put("name", "Secret Team Name");
        m.put("description", "Private description text");
        String course = created(owner, providerId, m);
        String courseId = read(course, "$.id");
        String url = coursesUrl(providerId) + "/" + courseId;

        Map<String, Object> edit = withVersion(m, course);
        edit.put("name", "Another Secret Name");
        edit.put("ageMax", 14);
        assertThat(putJson(owner, url, edit).getResponse().getStatus()).isEqualTo(200);
        assertThat(action(owner, providerId, courseId, "publish").getResponse().getStatus()).isEqualTo(200);
        assertThat(action(owner, providerId, courseId, "unpublish").getResponse().getStatus()).isEqualTo(200);
        assertThat(putJson(owner, url + "/accepting-applications", Map.of("accepting", false, "version", 3)).getResponse().getStatus())
                .isEqualTo(200);
        String copyId = read(action(owner, providerId, courseId, "duplicate").getResponse().getContentAsString(), "$.id");
        assertThat(action(owner, providerId, courseId, "archive").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(delete(coursesUrl(providerId) + "/" + copyId), owner).getResponse().getStatus()).isEqualTo(204);

        assertThat(actions(providerId)).containsExactly("COURSE_CREATED", "COURSE_UPDATED", "COURSE_PUBLISHED", "COURSE_UNPUBLISHED",
                "COURSE_UPDATED", "COURSE_DUPLICATED", "COURSE_ARCHIVED", "COURSE_DELETED");
        List<Map<String, Object>> rows = jdbc.queryForList("select action, actor_role, target_type, target_id::text as target_id, "
                + "details::text as details from activity_log where provider_id = ?::uuid and action like 'COURSE_%' order by id", providerId);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.get("actor_role")).isEqualTo("OWNER");
            assertThat(r.get("target_type")).isEqualTo("COURSE");
            assertThat(String.valueOf(r.get("details"))).doesNotContain("Secret").doesNotContain("Private");
        });
        // The update lists the names of the changed fields only.
        assertThat(String.valueOf(rows.get(1).get("details"))).contains("name", "ageMax").doesNotContain("14");
        assertThat(String.valueOf(rows.get(4).get("details"))).contains("acceptingApplications");
        assertThat(String.valueOf(rows.get(5).get("details"))).contains(courseId);
        assertThat(rows.get(7).get("target_id")).isEqualTo(copyId);
    }
}
