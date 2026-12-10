package com.kursbul.api.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Public course search (API step 5): every filter on a fixed set of ten published courses (four providers in Istanbul
 * and Ankara), text search with Turkish folding, distance, price normalisation, sorting, paging, validation.
 * The database is shared with the other test classes, so every search carries {@code q=<tag>}; the tag is part of
 * every course name of this class.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SearchTest extends SearchTestBase {

    private static final String TAG = newTag();

    // Course labels (the name is "<TAG> <label>").
    private static final String C1 = "Voleybol Çocuk Kişisel";
    private static final String C2 = "Genç Voleybol Takımı";
    private static final String C3 = "Esnek Program";
    private static final String C4 = "Piyano Online";
    private static final String C5 = "Matematik Hazırlık";
    private static final String C6 = "Özel Ders İngilizce";
    private static final String C7 = "Resim Evde";
    private static final String C8 = "Ebru Atölyesi";
    private static final String C9 = "Uzak Resim";
    private static final String C10 = "Pt Hizmeti";

    private int districtA;
    private int districtB;
    private int districtAnkara;
    private int cityIstanbul;
    private int neighborhoodA;
    private int branchSportsA;
    private int branchSportsB;
    private int categorySportsB;
    private int branchWithSubs;
    private int subBranch;
    private final Map<String, String> ids = new LinkedHashMap<>();

    @BeforeEach
    void fixture() throws Exception {
        if (!ids.isEmpty()) {
            return;
        }
        districtA = districtId(34, 0);
        districtB = districtId(34, 3);
        districtAnkara = districtId(6, 0);
        cityIstanbul = jdbc.queryForObject("select city_id from district where id = ?", Integer.class, districtA);
        neighborhoodA = jdbc.queryForObject("select id from neighborhood where district_id = ? order by id limit 1", Integer.class, districtA);

        branchSportsA = branchOf("SPORTS");
        categorySportsB = jdbc.queryForObject("select c.id from branch_category c where c.type = 'SPORTS' and c.id <> "
                + "(select category_id from branch where id = ?) order by c.id limit 1", Integer.class, branchSportsA);
        branchSportsB = jdbc.queryForObject("select id from branch where category_id = ? and active order by id limit 1", Integer.class, categorySportsB);
        branchWithSubs = jdbc.queryForObject("select s.branch_id from sub_branch s join branch b on b.id = s.branch_id join branch_category c "
                + "on c.id = b.category_id where c.type = 'SPORTS' and b.id not in (?, ?) group by s.branch_id having count(*) >= 2 "
                + "order by s.branch_id limit 1", Integer.class, branchSportsA, branchSportsB);
        subBranch = jdbc.queryForObject("select id from sub_branch where branch_id = ? order by id limit 1", Integer.class, branchWithSubs);
        int branchKisisel = jdbc.queryForObject("select id from branch where slug = 'kisisel-antrenorluk'", Integer.class);

        Login ownerA = manager();
        Login ownerB = manager();
        Login ownerC = manager();
        Login ownerD = manager();
        String pa = createProviderNamed(ownerA, "CLUB", TAG + " Yıldız Spor Kulübü");
        String pb = createProviderNamed(ownerB, "SCHOOL", TAG + " Merkez Okulu");
        String pc = createProviderNamed(ownerC, "INDIVIDUAL", TAG + " Eğitmen Ali");
        String pd = createProviderNamed(ownerD, "CLUB", TAG + " Ankara Kulübü");
        String la = venue(ownerA, pa, districtA, 40.99, 29.03, true, true, neighborhoodA, "ADDR-A", "HALL-A");
        String lb = venue(ownerB, pb, districtB, 41.015, 29.03, true, false, null, "ADDR-B", "HALL-B");
        String lc = venue(ownerB, pb, districtB, 41.2, 29.3, false, false, null, "ADDR-C", "HALL-C");
        String ld = venue(ownerD, pd, districtAnkara, 39.93, 32.86, true, true, null, "ADDR-D", "HALL-D");
        assertThat(mvc.perform(authed(putJson("/api/v1/providers/" + pc + "/service-areas", "{\"districtIds\":[" + districtAnkara + "]}"),
                ownerC.token())).andReturn().getResponse().getStatus()).isEqualTo(200);

        Map<String, Object> c1 = course("SPORTS", C1, la);
        c1.put("branchId", branchSportsA);
        c1.put("gender", "MALE");
        c1.put("tryoutRequired", true);
        c1.put("capacity", 20);
        ids.put(C1, publish(ownerA, pa, c1));

        Map<String, Object> c2 = course("SPORTS", C2, lb);
        c2.put("lessonFormat", "ONE_TO_ONE");
        c2.put("branchId", branchSportsB);
        c2.put("gender", "FEMALE");
        c2.put("ageMin", 10);
        c2.put("ageMax", 16);
        c2.put("free", false);
        c2.put("priceAmount", 1000);
        c2.put("billingPeriod", "MONTHLY");
        c2.put("freeTrial", true);
        c2.put("para", true);
        c2.put("equipmentNeeded", true);
        c2.put("equipmentRent", true);
        c2.put("equipmentDescription", "Rental balls");
        c2.put("scheduleSlots", List.of(slot(2, "09:00", "10:00")));
        ids.put(C2, publish(ownerB, pb, c2));

        Map<String, Object> c3 = course("SPORTS", C3, la);
        c3.put("branchId", branchWithSubs);
        c3.put("subBranchIds", List.of(subBranch));
        c3.put("ageMin", 6);
        c3.remove("ageMax");
        c3.put("free", false);
        c3.put("priceAmount", 100);
        c3.put("billingPeriod", "PER_SESSION");
        c3.put("disabilityApproach", "INCLUSIVE");
        c3.put("disabilityTypes", List.of("PHYSICAL"));
        c3.put("hasOtherFees", true);
        c3.put("otherFees", List.of("Registration"));
        c3.put("healthWarnings", "Not for people with heart conditions");
        c3.put("scheduleSlots", List.of(slot(4, "18:00", "19:00"), slot(5, "18:00", "19:00")));
        ids.put(C3, publish(ownerA, pa, c3));

        Map<String, Object> c4 = course("MUSIC", C4, null);
        c4.put("ageMin", 7);
        c4.put("ageMax", 14);
        c4.put("free", false);
        c4.put("priceAmount", 12000);
        c4.put("billingPeriod", "YEARLY");
        c4.put("equipmentNeeded", true);
        c4.put("equipmentProvided", true);
        c4.put("scheduleSlots", List.of(slot(6, "10:00", "11:00")));
        ids.put(C4, publish(ownerA, pa, c4));

        Map<String, Object> c5 = course("EDUCATION", C5, lb);
        c5.put("free", false);
        c5.put("priceAmount", 3000);
        c5.put("billingPeriod", "PER_TERM");
        c5.put("periodType", "SEASONAL");
        c5.put("startDate", "2027-02-01");
        c5.put("endDate", "2027-05-31");
        c5.put("scheduleSlots", List.of(slot(1, "19:00", "20:30")));
        ids.put(C5, publish(ownerB, pb, c5));

        Map<String, Object> c6 = course("EDUCATION", C6, null);
        c6.put("lessonFormat", "ONE_TO_ONE");
        c6.put("locationMode", "TO_BE_AGREED");
        c6.remove("gradeMin");
        c6.remove("gradeMax");
        c6.put("allGradeLevels", true);
        c6.put("free", false);
        c6.put("priceAmount", 500);
        c6.put("billingPeriod", "MONTHLY");
        ids.put(C6, publish(ownerC, pc, c6));

        Map<String, Object> c7 = course("ART", C7, null);
        c7.put("locationMode", "CLIENT_HOME");
        c7.put("ageMin", 5);
        c7.put("ageMax", 12);
        c7.put("free", false);
        c7.put("priceAmount", 400);
        c7.put("billingPeriod", "PER_TERM");
        ids.put(C7, publish(ownerC, pc, c7));

        Map<String, Object> c8 = course("CRAFTS_HOBBIES", C8, ld);
        c8.put("ageMin", 15);
        c8.put("ageMax", 60);
        c8.put("free", false);
        c8.put("priceAmount", 200);
        c8.put("billingPeriod", "MONTHLY");
        c8.put("hasOtherFees", true);
        c8.put("otherFees", List.of("Materials"));
        ids.put(C8, publish(ownerD, pd, c8));

        Map<String, Object> c9 = course("ART", C9, lc);
        ids.put(C9, publish(ownerB, pb, c9));
        assertThat(putStatus(ownerB, "/api/v1/providers/" + pb + "/courses/" + ids.get(C9) + "/accepting-applications",
                "{\"accepting\":false,\"version\":" + courseVersion(ids.get(C9)) + "}")).isEqualTo(200);

        Map<String, Object> c10 = course("SPORTS", C10, la);
        c10.put("lessonFormat", "ONE_TO_ONE");
        c10.put("branchId", branchKisisel);
        ids.put(C10, publish(ownerA, pa, c10));
    }

    private int courseVersion(String courseId) {
        return jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, courseId);
    }

    private int putStatus(Login who, String url, String body) throws Exception {
        return mvc.perform(authed(putJson(url, body), who.token())).andReturn().getResponse().getStatus();
    }

    private Map<String, Object> course(String type, String label, String venueId) {
        Map<String, Object> m = courseBody(type, TAG + " " + label);
        if (venueId != null) {
            m.put("locationMode", "VENUE");
            m.put("locationId", venueId);
        }
        return m;
    }

    // ---------------------------------------------------------------- request helpers

    private MockHttpServletRequestBuilder request(boolean withTag, String... kv) {
        MockHttpServletRequestBuilder b = get("/api/v1/courses/search");
        boolean hasQ = false;
        for (int i = 0; i < kv.length; i += 2) {
            hasQ |= kv[i].equals("q");
            b.param(kv[i], kv[i + 1]);
        }
        if (withTag && !hasQ) {
            b.param("q", TAG);
        }
        return b;
    }

    private MvcResult call(boolean withTag, String... kv) throws Exception {
        return mvc.perform(request(withTag, kv)).andReturn();
    }

    private String body(String... kv) throws Exception {
        MvcResult r = call(true, kv);
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse().getContentAsString();
    }

    private List<String> labelList(String body) {
        List<String> names = JsonPath.read(body, "$.items[*].name");
        return names.stream().map(n -> n.substring(TAG.length() + 1)).toList();
    }

    /** The labels found for the tag plus the extra parameters, in result order. */
    private List<String> ordered(String... kv) throws Exception {
        return labelList(body(kv));
    }

    private Set<String> found(String... kv) throws Exception {
        return new LinkedHashSet<>(ordered(kv));
    }

    private static Set<String> set(String... labels) {
        return new LinkedHashSet<>(List.of(labels));
    }

    private static final Set<String> ALL = set(C1, C2, C3, C4, C5, C6, C7, C8, C9, C10);

    private static Set<String> allExcept(String... labels) {
        Set<String> s = new LinkedHashSet<>(ALL);
        s.removeAll(List.of(labels));
        return s;
    }

    private int errorStatus(String... kv) throws Exception {
        return call(false, kv).getResponse().getStatus();
    }

    private String errorCode(String... kv) throws Exception {
        return read(call(false, kv).getResponse().getContentAsString(), "$.code");
    }

    // ---------------------------------------------------------------- basics

    @Test
    void worksWithoutATokenAndReturnsAllPublishedCoursesNewestFirst() throws Exception {
        String body = body();
        assertThat(JsonPath.<Integer>read(body, "$.totalElements")).isEqualTo(10);
        assertThat(JsonPath.<Integer>read(body, "$.size")).isEqualTo(20);
        assertThat(JsonPath.<Integer>read(body, "$.page")).isZero();
        List<String> order = labelList(body);
        assertThat(order).hasSize(10);
        assertThat(order.get(0)).isEqualTo(C10);
        assertThat(order.get(9)).isEqualTo(C1);
    }

    @Test
    void alsoWorksWithATokenAndIgnoresAStaleOne() throws Exception {
        Login user = plainUser();
        assertThat(mvc.perform(authed(request(true), user.token())).andReturn().getResponse().getStatus()).isEqualTo(200);
        // A bad token on a public route is ignored, not a 401.
        assertThat(mvc.perform(authed(request(true), "not.a.token")).andReturn().getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void cardHasTheDocumentedFieldsAndNoPrivateOnes() throws Exception {
        String body = body("q", TAG + " voleybol cocuk");
        assertThat(labelList(body)).containsExactly(C1);
        Map<String, Object> c = JsonPath.read(body, "$.items[0]");
        assertThat(c).containsKeys("id", "name", "type", "lessonFormat", "provider", "branch", "subBranches", "locationMode", "online",
                "cityName", "districtName", "neighborhoodName", "distanceKm", "ageMin", "ageMax", "gender", "schedule", "sessionsPerWeek",
                "hoursPerWeek", "free", "priceAmount", "billingPeriod", "monthlyPrice", "capacity", "acceptingApplications", "badges", "publishedAt");
        assertThat(c).doesNotContainKeys("addressLine", "latitude", "longitude", "geo", "locationId", "email", "phone", "version", "status", "description");
        assertThat(JsonPath.<String>read(body, "$.items[0].gender")).isEqualTo("MALE");
        assertThat(JsonPath.<Integer>read(body, "$.items[0].sessionsPerWeek")).isEqualTo(2);
        assertThat(JsonPath.<Double>read(body, "$.items[0].hoursPerWeek")).isEqualTo(3.0);
        assertThat(JsonPath.<Integer>read(body, "$.items[0].capacity")).isEqualTo(20);
        assertThat(JsonPath.<Boolean>read(body, "$.items[0].badges.tryoutRequired")).isTrue();
        assertThat(JsonPath.<Boolean>read(body, "$.items[0].badges.wheelchairAccessible")).isTrue();
        assertThat(JsonPath.<String>read(body, "$.items[0].provider.name")).isEqualTo(TAG + " Yıldız Spor Kulübü");
        assertThat(JsonPath.<String>read(body, "$.items[0].schedule[0].startTime")).startsWith("17:00");
        assertThat(body).doesNotContain("ADDR-A").doesNotContain("HALL-A");
        // The gender is a sports value only.
        assertThat((Object) JsonPath.read(body("q", TAG + " piyano"), "$.items[0].gender")).isNull();
    }

    // ---------------------------------------------------------------- catalogue filters

    @Test
    void typesAreOrInsideAndAndAcrossFilters() throws Exception {
        assertThat(found("types", "MUSIC,EDUCATION")).isEqualTo(set(C4, C5, C6));
        assertThat(found("types", "SPORTS")).isEqualTo(set(C1, C2, C3, C10));
        assertThat(found("types", "MUSIC,EDUCATION", "lessonFormat", "ONE_TO_ONE")).isEqualTo(set(C6));
        assertThat(found("lessonFormat", "ONE_TO_ONE")).isEqualTo(set(C2, C6, C10));
        assertThat(found("types", "MUSIC", "lessonFormat", "ONE_TO_ONE")).isEmpty();
    }

    @Test
    void branchCategoryAndSubBranchFilters() throws Exception {
        assertThat(found("branchIds", String.valueOf(branchSportsB))).isEqualTo(set(C2));
        assertThat(found("branchIds", branchSportsA + "," + branchSportsB)).isEqualTo(set(C1, C2));
        assertThat(found("categoryIds", String.valueOf(categorySportsB))).contains(C2).doesNotContain(C1, C4);
        assertThat(found("subBranchIds", String.valueOf(subBranch))).isEqualTo(set(C3));
        assertThat(found("branchIds", String.valueOf(branchSportsA), "types", "MUSIC")).isEmpty();
    }

    @Test
    void providerTypeFilter() throws Exception {
        assertThat(found("providerTypes", "SCHOOL")).isEqualTo(set(C2, C5, C9));
        assertThat(found("providerTypes", "INDIVIDUAL")).isEqualTo(set(C6, C7));
        assertThat(found("providerTypes", "SCHOOL,INDIVIDUAL")).isEqualTo(set(C2, C5, C9, C6, C7));
        assertThat(found("providerTypes", "SCHOOL", "types", "ART")).isEqualTo(set(C9));
    }

    // ---------------------------------------------------------------- people

    @Test
    void ageMatchesTheAgeRangeAndOpenEndedRanges() throws Exception {
        assertThat(found("age", "10")).isEqualTo(set(C1, C2, C3, C4, C7, C9, C10));
        assertThat(found("age", "6")).isEqualTo(set(C3, C7));
        assertThat(found("age", "70")).isEqualTo(set(C3));
        assertThat(found("age", "16")).isEqualTo(set(C2, C3, C8));
    }

    @Test
    void educationIsMatchedByGradeAndOtherTypesByAge() throws Exception {
        assertThat(found("grade", "10")).isEqualTo(set(C5, C6));
        assertThat(found("grade", "3")).isEqualTo(set(C6));
        assertThat(found("grade", "13")).isEqualTo(set(C6));
        // Age or grade: either one may fit, depending on the course type.
        assertThat(found("age", "70", "grade", "10")).isEqualTo(set(C3, C5, C6));
    }

    @Test
    void genderIsASportsRuleMaleAlsoShowsAllGenders() throws Exception {
        assertThat(found("gender", "MALE")).isEqualTo(allExcept(C2));
        assertThat(found("gender", "FEMALE")).isEqualTo(allExcept(C1));
        assertThat(found("gender", "ALL")).isEqualTo(ALL);
        assertThat(found("gender", "MALE", "types", "SPORTS")).isEqualTo(set(C1, C3, C10));
        // Not applied to the other types: a music course is returned for MALE and FEMALE alike.
        assertThat(found("gender", "FEMALE", "types", "MUSIC")).isEqualTo(set(C4));
    }

    // ---------------------------------------------------------------- schedule

    @Test
    void dayAndTimeFiltersLookAtTheSameSlot() throws Exception {
        assertThat(found("days", "1")).isEqualTo(set(C1, C5, C6, C7, C8, C9, C10));
        assertThat(found("days", "6")).isEqualTo(set(C4));
        assertThat(found("days", "2,6")).isEqualTo(set(C2, C4));
        // Monday after 18:00: only the Monday evening lesson, not courses that start at 17:00 on Monday.
        assertThat(found("days", "1", "startAfter", "18:00")).isEqualTo(set(C5));
        assertThat(found("endBefore", "11:00")).isEqualTo(set(C2, C4));
        assertThat(found("days", "2", "endBefore", "11:00", "startAfter", "09:00")).isEqualTo(set(C2));
    }

    @Test
    void sessionsAndHoursPerWeek() throws Exception {
        assertThat(found("maxSessionsPerWeek", "1")).isEqualTo(set(C2, C4, C5));
        assertThat(found("minSessionsPerWeek", "2")).isEqualTo(allExcept(C2, C4, C5));
        assertThat(found("maxHoursPerWeek", "1")).isEqualTo(set(C2, C4));
        assertThat(found("minHoursPerWeek", "3")).isEqualTo(set(C1, C6, C7, C8, C9, C10));
    }

    // ---------------------------------------------------------------- price

    @Test
    void freeAndPaid() throws Exception {
        assertThat(found("free", "true")).isEqualTo(set(C1, C9, C10));
        assertThat(found("free", "false")).isEqualTo(allExcept(C1, C9, C10));
    }

    @Test
    void priceIsComparedAsAMonthlyEquivalent() throws Exception {
        // 12 000 per year = 1 000 per month; 100 per session x 2 sessions x 52/12 = 866.67; 3000 per term of 120 days = 760.9.
        assertThat(found("minPrice", "900")).isEqualTo(set(C2, C4));
        assertThat(found("minPrice", "850", "maxPrice", "900")).isEqualTo(set(C3));
        assertThat(found("minPrice", "700", "maxPrice", "800")).isEqualTo(set(C5));
        assertThat(found("maxPrice", "300")).isEqualTo(set(C1, C9, C10, C8));
        // A course without a comparable monthly price (400 per term, all year) never matches a price bound.
        assertThat(found("minPrice", "0")).isEqualTo(allExcept(C7));
        assertThat(found("maxPrice", "99999")).isEqualTo(allExcept(C7));

        Map<String, BigDecimal> monthly = new LinkedHashMap<>();
        List<Map<String, Object>> items = JsonPath.read(body("minPrice", "0"), "$.items");
        for (Map<String, Object> item : items) {
            Object m = item.get("monthlyPrice");
            monthly.put(((String) item.get("name")).substring(TAG.length() + 1), m == null ? null : new BigDecimal(m.toString()));
        }
        assertThat(monthly.get(C2)).isEqualByComparingTo("1000");
        assertThat(monthly.get(C4)).isEqualByComparingTo("1000");
        assertThat(monthly.get(C3).doubleValue()).isCloseTo(100 * 2 * 52.0 / 12, within(0.01));
        assertThat(monthly.get(C5).doubleValue()).isCloseTo(3000.0 / (120 / (365.25 / 12)), within(0.01));
        assertThat(monthly.get(C1)).isNull();

        // The card shows the real price and period, and no monthly figure for the course without a conversion.
        String all = body();
        String c7 = "$.items[?(@.name=='" + TAG + " " + C7 + "')]";
        assertThat(JsonPath.<List<Object>>read(all, c7 + ".monthlyPrice").get(0)).isNull();
        assertThat(JsonPath.<List<String>>read(all, c7 + ".billingPeriod").get(0)).isEqualTo("PER_TERM");
        assertThat(JsonPath.<List<Number>>read(all, c7 + ".priceAmount").get(0).intValue()).isEqualTo(400);
    }

    @Test
    void sortByPriceUsesTheMonthlyEquivalentAndPutsUncomparableLast() throws Exception {
        List<String> order = ordered("sort", "PRICE");
        assertThat(order.subList(0, 3)).containsExactlyInAnyOrder(C1, C9, C10);
        assertThat(order.subList(3, 7)).containsExactly(C8, C6, C5, C3);
        assertThat(order.subList(7, 9)).containsExactlyInAnyOrder(C2, C4);
        assertThat(order.get(9)).isEqualTo(C7);
    }

    @Test
    void sortByPriceDescendingMirrorsPriceAndKeepsUncomparableLast() throws Exception {
        List<String> order = ordered("sort", "PRICE_DESC");
        assertThat(order.subList(0, 2)).containsExactlyInAnyOrder(C2, C4);
        assertThat(order.subList(2, 6)).containsExactly(C3, C5, C6, C8);
        assertThat(order.subList(6, 9)).containsExactlyInAnyOrder(C1, C9, C10);
        assertThat(order.get(9)).isEqualTo(C7);
    }

    @Test
    void sortByAgeOldestIsTheReverseOfNewest() throws Exception {
        List<String> order = ordered("sort", "OLDEST");
        assertThat(order).hasSize(10);
        assertThat(order.get(0)).isEqualTo(C1);
        assertThat(order.get(9)).isEqualTo(C10);
    }

    @Test
    void sortByNameFoldsTurkishLetters() throws Exception {
        List<String> asc = List.of(C8, C3, C2, C5, C6, C4, C10, C7, C9, C1);
        assertThat(ordered("sort", "NAME_ASC")).containsExactlyElementsOf(asc);
        assertThat(ordered("sort", "NAME_DESC")).containsExactlyElementsOf(asc.reversed());
    }

    @Test
    void lessonFormatAcceptsSeveralValuesRepeatedOrCommaSeparated() throws Exception {
        assertThat(found("lessonFormat", "GROUP")).isEqualTo(allExcept(C2, C6, C10));
        assertThat(found("lessonFormat", "ONE_TO_ONE,GROUP")).isEqualTo(ALL);
        assertThat(found("lessonFormat", "ONE_TO_ONE", "lessonFormat", "GROUP")).isEqualTo(ALL);
        assertThat(found("lessonFormat", "GROUP", "lessonFormat", "GROUP")).isEqualTo(allExcept(C2, C6, C10));
    }

    @Test
    void deliveryModesPickInPersonOnlineOrBoth() throws Exception {
        assertThat(found("deliveryModes", "ONLINE")).isEqualTo(set(C4));
        assertThat(found("deliveryModes", "IN_PERSON")).isEqualTo(allExcept(C4));
        assertThat(found("deliveryModes", "IN_PERSON,ONLINE")).isEqualTo(ALL);
        assertThat(found("deliveryModes", "IN_PERSON", "deliveryModes", "ONLINE")).isEqualTo(ALL);
        // One mode wins over the older online flag.
        assertThat(found("deliveryModes", "IN_PERSON", "online", "true")).isEqualTo(allExcept(C4));
        // Both modes near a place also bring online and "to be agreed" courses.
        assertThat(found("deliveryModes", "IN_PERSON,ONLINE", "lat", "40.99", "lng", "29.03")).contains(C4, C6).doesNotContain(C7);
        // Combined with a lesson format (AND between groups).
        assertThat(found("deliveryModes", "IN_PERSON", "lessonFormat", "ONE_TO_ONE")).isEqualTo(set(C2, C6, C10));
        assertThat(errorStatus("deliveryModes", "HYBRID")).isEqualTo(400);
    }

    // ---------------------------------------------------------------- period

    @Test
    void periodTypeAndDateRange() throws Exception {
        assertThat(found("periodTypes", "SEASONAL")).isEqualTo(set(C5));
        assertThat(found("periodTypes", "SEASONAL,FIXED_DURATION")).isEqualTo(set(C5));
        assertThat(found("periodTypes", "ALL_YEAR")).isEqualTo(allExcept(C5));
        // All-year courses run in every period; the seasonal one only while it runs.
        assertThat(found("dateFrom", "2028-01-01")).isEqualTo(allExcept(C5));
        assertThat(found("dateTo", "2027-01-01")).isEqualTo(allExcept(C5));
        assertThat(found("dateFrom", "2027-03-01", "dateTo", "2027-03-15")).isEqualTo(ALL);
        assertThat(found("dateFrom", "2027-05-31", "dateTo", "2027-06-30")).isEqualTo(ALL);
    }

    // ---------------------------------------------------------------- flags

    @Test
    void sportsOnlyAndOtherToggles() throws Exception {
        assertThat(found("para", "true")).isEqualTo(set(C2));
        assertThat(found("para", "false")).isEqualTo(ALL);
        assertThat(found("tryoutRequired", "true")).isEqualTo(set(C1));
        // "No tryout" is a sports question: other types are not returned for it.
        assertThat(found("tryoutRequired", "false")).isEqualTo(set(C2, C3, C10));
        assertThat(found("freeTrial", "true")).isEqualTo(set(C2));
        assertThat(found("acceptingApplications", "true")).isEqualTo(allExcept(C9));
        assertThat(found("noExtraFees", "true")).isEqualTo(allExcept(C3, C8));
        assertThat(found("equipment", "RENTAL")).isEqualTo(set(C2));
        assertThat(found("equipment", "PROVIDED")).isEqualTo(set(C4));
        assertThat(found("equipment", "NONE_NEEDED")).isEqualTo(allExcept(C2, C4));
    }

    @Test
    void inclusiveAndAccessibilityFilters() throws Exception {
        assertThat(found("openToDisabilities", "true")).isEqualTo(set(C3));
        assertThat(found("disabilityTypes", "PHYSICAL")).isEqualTo(set(C3));
        assertThat(found("disabilityTypes", "VISUAL")).isEmpty();
        assertThat(found("disabilityTypes", "VISUAL,PHYSICAL")).isEqualTo(set(C3));
        assertThat(found("disabilityApproach", "INCLUSIVE")).isEqualTo(set(C3));
        assertThat(found("disabilityApproach", "STANDARD")).isEqualTo(allExcept(C3));
        // Venues: Istanbul A and Ankara D answered yes, B and C answered no.
        assertThat(found("wheelchairAccessible", "true")).isEqualTo(set(C1, C3, C10, C8));
        assertThat(found("accessibilityFeatures", "STEP_FREE_ACCESS,ACCESSIBLE_TOILET")).isEqualTo(set(C1, C3, C10, C8));
        assertThat(found("accessibilityFeatures", "STEP_FREE_ACCESS,LIFT_OR_SINGLE_FLOOR")).isEmpty();
        String body = body("q", TAG + " esnek");
        assertThat(JsonPath.<Boolean>read(body, "$.items[0].badges.inclusive")).isTrue();
        assertThat(JsonPath.<Boolean>read(body, "$.items[0].badges.healthWarning")).isTrue();
        assertThat(JsonPath.<String>read(body, "$.items[0].badges.disabilityApproach")).isEqualTo("INCLUSIVE");
    }

    // ---------------------------------------------------------------- location

    @Test
    void nearMeUsesTheRadiusAndSortsByDistance() throws Exception {
        List<String> order = ordered("lat", "40.99", "lng", "29.03");
        // Default radius 10 km: the venue at the point (3 courses) and the one 2.8 km away (2). Online, home visits,
        // Ankara and the 32 km venue are out.
        assertThat(order.subList(0, 3)).containsExactlyInAnyOrder(C1, C3, C10);
        assertThat(order.subList(3, 5)).containsExactlyInAnyOrder(C2, C5);
        assertThat(order).hasSize(5);

        String body = body("lat", "40.99", "lng", "29.03");
        assertThat(JsonPath.<Number>read(body, "$.items[0].distanceKm").doubleValue()).isEqualTo(0.0);
        assertThat(JsonPath.<Number>read(body, "$.items[4].distanceKm").doubleValue()).isBetween(2.7, 2.9);

        assertThat(found("lat", "40.99", "lng", "29.03", "radiusKm", "1")).isEqualTo(set(C1, C3, C10));
        assertThat(found("lat", "40.99", "lng", "29.03", "radiusKm", "50")).isEqualTo(set(C1, C3, C10, C2, C5, C9));
        assertThat(ordered("lat", "40.99", "lng", "29.03", "radiusKm", "50").get(5)).isEqualTo(C9);
        // Sort by distance is the default with a point, and can be asked for explicitly.
        assertThat(ordered("lat", "40.99", "lng", "29.03", "sort", "DISTANCE")).isEqualTo(order);
        // Other filters still apply (AND).
        assertThat(found("lat", "40.99", "lng", "29.03", "types", "EDUCATION")).isEqualTo(set(C5));
    }

    @Test
    void onlineCoursesAreExcludedFromLocationSearchesUnlessAsked() throws Exception {
        assertThat(found("lat", "40.99", "lng", "29.03")).doesNotContain(C4, C6, C7);
        List<String> order = ordered("lat", "40.99", "lng", "29.03", "includeOnline", "true");
        assertThat(order).hasSize(7).contains(C4, C6).doesNotContain(C7);
        // Courses without a venue have no distance and come last.
        assertThat(order.subList(5, 7)).containsExactlyInAnyOrder(C4, C6);
        String body = body("lat", "40.99", "lng", "29.03", "includeOnline", "true");
        assertThat((Object) JsonPath.read(body, "$.items[5].distanceKm")).isNull();
        assertThat((Object) JsonPath.read(body, "$.items[6].distanceKm")).isNull();
    }

    @Test
    void onlineToggleReturnsOnlyOnlineCourses() throws Exception {
        assertThat(found("online", "true")).isEqualTo(set(C4));
        assertThat(found("online", "true", "lat", "40.99", "lng", "29.03")).isEqualTo(set(C4));
        assertThat(found("online", "true", "types", "SPORTS")).isEmpty();
    }

    @Test
    void inPersonLeavesOnlineCoursesOut() throws Exception {
        assertThat(found("online", "false")).isEqualTo(allExcept(C4));
        // With a place, includeOnline cannot bring online courses back; "to be agreed" ones still can.
        assertThat(found("online", "false", "lat", "40.99", "lng", "29.03", "includeOnline", "true")).doesNotContain(C4).contains(C6);
    }

    @Test
    void chosenPlaceByNeighbourhoodDistrictAndCity() throws Exception {
        assertThat(found("districtId", String.valueOf(districtA))).isEqualTo(set(C1, C3, C10));
        assertThat(found("neighborhoodId", String.valueOf(neighborhoodA))).isEqualTo(set(C1, C3, C10));
        assertThat(found("districtId", String.valueOf(districtB))).isEqualTo(set(C2, C5, C9));
        assertThat(found("cityId", String.valueOf(cityIstanbul))).isEqualTo(set(C1, C2, C3, C5, C9, C10));
        // Ankara: the venue course and the home-visit course of an individual with an Ankara service area.
        assertThat(found("districtId", String.valueOf(districtAnkara))).isEqualTo(set(C8, C7));
        assertThat(found("districtId", String.valueOf(districtAnkara), "includeOnline", "true")).isEqualTo(set(C8, C7, C4, C6));
        assertThat(found("districtId", String.valueOf(districtA), "types", "MUSIC")).isEmpty();
        assertThat(found("districtId", String.valueOf(districtA), "cityId", String.valueOf(cityIstanbul))).isEqualTo(set(C1, C3, C10));
        assertThat(found("districtId", String.valueOf(districtAnkara), "cityId", String.valueOf(cityIstanbul))).isEmpty();
    }

    // ---------------------------------------------------------------- text

    @Test
    void textSearchFoldsTurkishLettersOnBothSides() throws Exception {
        assertThat(found("q", TAG + " kisisel")).isEqualTo(set(C1, C10));
        assertThat(found("q", TAG + " KİŞİSEL")).isEqualTo(set(C1, C10));
        assertThat(found("q", TAG + " Kişisel")).isEqualTo(set(C1, C10));
        assertThat(found("q", TAG + " KISISEL")).isEqualTo(set(C1, C10));
        assertThat(found("q", TAG + " cocuk")).isEqualTo(set(C1));
        assertThat(found("q", TAG + " ÇOCUK")).isEqualTo(set(C1));
        assertThat(found("q", TAG + " genc")).isEqualTo(set(C2));
        assertThat(found("q", TAG + " Hazırlık")).isEqualTo(set(C5));
        assertThat(found("q", TAG + " hazirlik")).isEqualTo(set(C5));
        assertThat(found("q", TAG + " ingilizce ozel ders")).isEqualTo(set(C6));
        assertThat(found("q", TAG + " nomatchatall")).isEmpty();
    }

    @Test
    void textSearchMatchesProviderNameBranchAndAliases() throws Exception {
        // Provider name: the courses of provider A, not B.
        assertThat(found("q", TAG + " yildiz")).isEqualTo(set(C1, C3, C4, C10));
        assertThat(found("q", TAG + " EĞİTMEN")).isEqualTo(set(C6, C7));
        // Alias of the branch "Kişisel Antrenörlük": "kişisel antrenman" (the word "antrenman" is in no name).
        assertThat(found("q", TAG + " antrenman")).isEqualTo(set(C10));
        assertThat(found("q", TAG + " özel antrenör")).isEqualTo(set(C10));
        // Branch name of the sub-branch course.
        String branchName = jdbc.queryForObject("select name_tr from branch where id = ?", String.class, branchWithSubs);
        assertThat(found("q", TAG + " " + branchName.toUpperCase(java.util.Locale.forLanguageTag("tr")))).contains(C3);
    }

    @Test
    void likeWildcardsInTheQueryAreLiteral() throws Exception {
        assertThat(found("q", TAG + " %")).isEmpty();
        assertThat(found("q", TAG + " _")).isEmpty();
        assertThat(found("q", TAG + " v_leybol")).isEmpty();
        assertThat(found("q", TAG + " \\")).isEmpty();
    }

    @Test
    void textIsTrimmedAndBlankMeansNoTextFilter() throws Exception {
        assertThat(found("q", "   " + TAG + "   ")).isEqualTo(ALL);
        assertThat(call(false, "q", "   ").getResponse().getStatus()).isEqualTo(200);
        assertThat(call(false).getResponse().getStatus()).isEqualTo(200);
        // Blank q is no filter: the same total as without q at all.
        assertThat(JsonPath.<Integer>read(call(false, "q", "   ").getResponse().getContentAsString(), "$.totalElements"))
                .isEqualTo(JsonPath.<Integer>read(call(false).getResponse().getContentAsString(), "$.totalElements"));
    }

    @Test
    void relevanceSortPutsNameMatchesFirst() throws Exception {
        List<String> order = ordered("q", TAG + " voleybol", "sort", "RELEVANCE");
        assertThat(order).containsExactlyInAnyOrder(C1, C2);
        assertThat(order.get(0)).isEqualTo(C1);
    }

    // ---------------------------------------------------------------- sorting and paging

    @Test
    void newestIsTheDefaultWithoutAPoint() throws Exception {
        List<String> order = ordered();
        assertThat(order.get(0)).isEqualTo(C10);
        assertThat(ordered("sort", "NEWEST")).isEqualTo(order);
    }

    @Test
    void pagingReturnsTheTotalAndRespectsPageAndSize() throws Exception {
        String first = body("size", "4");
        assertThat(JsonPath.<Integer>read(first, "$.totalElements")).isEqualTo(10);
        assertThat(JsonPath.<Integer>read(first, "$.totalPages")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(first, "$.size")).isEqualTo(4);
        assertThat(labelList(first)).hasSize(4);
        assertThat(labelList(body("size", "4", "page", "2"))).hasSize(2);
        String beyond = body("size", "4", "page", "9");
        assertThat(labelList(beyond)).isEmpty();
        assertThat(JsonPath.<Integer>read(beyond, "$.totalElements")).isEqualTo(10);
        // The pages together are the whole result, without gaps or repeats.
        List<String> all = new ArrayList<>();
        for (int p = 0; p < 3; p++) {
            all.addAll(labelList(body("size", "4", "page", String.valueOf(p))));
        }
        assertThat(all).isEqualTo(ordered());
        assertThat(JsonPath.<Integer>read(body("size", "50"), "$.size")).isEqualTo(50);
    }

    // ---------------------------------------------------------------- validation

    @Test
    void invalidInputIsRefusedWith400() throws Exception {
        assertThat(errorStatus("lat", "91", "lng", "29")).isEqualTo(400);
        assertThat(errorCode("lat", "91", "lng", "29")).isEqualTo("VALIDATION_FAILED");
        assertThat(errorStatus("lat", "-91", "lng", "29")).isEqualTo(400);
        assertThat(errorStatus("lat", "40", "lng", "181")).isEqualTo(400);
        assertThat(errorStatus("lat", "40", "lng", "-181")).isEqualTo(400);
        assertThat(errorStatus("lat", "abc", "lng", "29")).isEqualTo(400);
        assertThat(errorCode("lat", "40")).isEqualTo("LOCATION_INCOMPLETE");
        assertThat(errorCode("lng", "29")).isEqualTo("LOCATION_INCOMPLETE");
        assertThat(errorStatus("lat", "40", "lng", "29", "radiusKm", "51")).isEqualTo(400);
        assertThat(errorStatus("lat", "40", "lng", "29", "radiusKm", "0")).isEqualTo(400);
        assertThat(errorStatus("size", "51")).isEqualTo(400);
        assertThat(errorCode("size", "51")).isEqualTo("VALIDATION_FAILED");
        assertThat(errorStatus("size", "0")).isEqualTo(400);
        assertThat(errorStatus("page", "-1")).isEqualTo(400);
        assertThat(errorStatus("q", "x".repeat(101))).isEqualTo(400);
        assertThat(errorStatus("q", "x".repeat(100))).isEqualTo(200);
        assertThat(errorStatus("q", "  " + "x".repeat(100) + "  ")).isEqualTo(200);
        assertThat(errorStatus("types", "UNKNOWN_TYPE")).isEqualTo(400);
        assertThat(errorStatus("age", "121")).isEqualTo(400);
        assertThat(errorStatus("grade", "14")).isEqualTo(400);
        assertThat(errorStatus("days", "8")).isEqualTo(400);
        assertThat(errorStatus("startAfter", "25:00")).isEqualTo(400);
        assertThat(errorStatus("dateFrom", "not-a-date")).isEqualTo(400);
        assertThat(errorStatus("minPrice", "-1")).isEqualTo(400);
        assertThat(errorStatus("sort", "RANDOM")).isEqualTo(400);
    }

    @Test
    void sortsThatNeedMoreInputAreRefusedAndRangesMustBeOrdered() throws Exception {
        assertThat(errorCode("sort", "DISTANCE")).isEqualTo("SORT_NEEDS_LOCATION");
        assertThat(errorCode("sort", "RELEVANCE")).isEqualTo("SORT_NEEDS_QUERY");
        assertThat(errorCode("sort", "RELEVANCE", "q", "   ")).isEqualTo("SORT_NEEDS_QUERY");
        assertThat(errorCode("minPrice", "10", "maxPrice", "5")).isEqualTo("INVALID_RANGE");
        assertThat(errorCode("minSessionsPerWeek", "3", "maxSessionsPerWeek", "1")).isEqualTo("INVALID_RANGE");
        assertThat(errorCode("minHoursPerWeek", "3", "maxHoursPerWeek", "1")).isEqualTo("INVALID_RANGE");
        assertThat(errorCode("dateFrom", "2027-02-01", "dateTo", "2027-01-01")).isEqualTo("INVALID_RANGE");
    }

    @Test
    void unknownQueryParametersAreIgnored() throws Exception {
        assertThat(found("unknown", "1", "status", "DRAFT", "providerId", "x")).isEqualTo(ALL);
    }

    @Test
    void injectionStringsAreJustText() throws Exception {
        String evil = "' or 1=1; drop table course; --";
        assertThat(call(false, "q", evil).getResponse().getStatus()).isEqualTo(200);
        assertThat(found("q", TAG + " " + evil)).isEmpty();
        assertThat(jdbc.queryForObject("select count(*) from course where name like ?", Integer.class, TAG + "%")).isEqualTo(10);
    }
}
