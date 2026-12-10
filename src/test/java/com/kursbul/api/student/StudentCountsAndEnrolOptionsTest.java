package com.kursbul.api.student;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Student counts per status, per-course options on create, and the course price on the enrolment (doc 30). */
class StudentCountsAndEnrolOptionsTest extends StudentTestBase {

    private String paidCourse(Org org, boolean withDiscount) throws Exception {
        return course(org, "SPORTS", b -> {
            b.put("free", false);
            b.put("priceAmount", new BigDecimal("200"));
            b.put("billingPeriod", "MONTHLY");
            b.put("ageMin", 5);
            b.put("ageMax", 80);
            if (withDiscount) {
                b.put("discountType", "PERCENT");
                b.put("discountValue", 25);
            }
        });
    }

    private int studentRows(Org org) {
        return jdbc.queryForObject("select count(*) from student where provider_id = ?::uuid", Integer.class, org.providerId());
    }

    private int enrolmentRows(Org org) {
        return jdbc.queryForObject("select count(*) from course_enrolment e join student s on s.id = e.student_id where s.provider_id = ?::uuid",
                Integer.class, org.providerId());
    }

    private BigDecimal personalAmount(String studentId, String courseId) {
        return jdbc.queryForObject("select personal_amount from course_enrolment where student_id = ?::uuid and course_id = ?::uuid",
                BigDecimal.class, studentId, courseId);
    }

    // ---------------------------------------------------------------- counts

    @Test
    void countsPerStatusFollowTheListFiltersExceptTheStatus() throws Exception {
        Org org = org();
        String url = studentsUrl(org) + "/counts";
        String none = ok(call(org.owner(), "GET", url, null), 200);
        assertThat(JsonPath.<Integer>read(none, "$.total")).isZero();
        assertThat(JsonPath.<Integer>read(none, "$.byStatus.ACTIVE")).isZero();
        assertThat(JsonPath.<Integer>read(none, "$.byStatus.PASSIVE")).isZero();

        String course = course(org, "SPORTS", null);
        Map<String, Object> ece = childStudent("Ece", "Cagli");
        ece.put("courseIds", List.of(course));
        String ece1 = read(createStudent(org.owner(), org, ece), "$.id");
        createStudent(org.owner(), org, childStudent("Mert", "Kaya"));
        String ada = read(createStudent(org.owner(), org, adultStudent("Ada", "Demir")), "$.id");
        ok(call(org.owner(), "POST", studentsUrl(org) + "/" + ada + "/status", Map.of("status", "PASSIVE")), 200);

        String all = ok(call(org.staff(), "GET", url, null), 200);
        assertThat(JsonPath.<Integer>read(all, "$.total")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(all, "$.byStatus.ACTIVE")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(all, "$.byStatus.PASSIVE")).isEqualTo(1);

        String inCourse = ok(call(org.owner(), "GET", url + "?courseId=" + course, null), 200);
        assertThat(JsonPath.<Integer>read(inCourse, "$.total")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(inCourse, "$.byStatus.ACTIVE")).isEqualTo(1);
        String search = ok(call(org.owner(), "GET", url + "?q=cagl", null), 200); // the same folded name search as the list
        assertThat(JsonPath.<Integer>read(search, "$.total")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", url + "?source=MANUAL", null), 200), "$.total")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", url + "?appliedViaApp=true", null), 200), "$.total")).isZero();
        // A status filter is not a parameter here: the totals stay the same.
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", url + "?status=PASSIVE", null), 200), "$.total")).isEqualTo(3);
        // The numbers match the list of each tab.
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", studentsUrl(org) + "?status=PASSIVE", null), 200), "$.totalElements")).isEqualTo(1);
        assertThat(ece1).isNotBlank();
    }

    @Test
    void countsRefuseAForeignCourseAndOtherPeople() throws Exception {
        Org org = org();
        Org other = org();
        String foreignCourse = course(other, "SPORTS", null);
        Map<String, Object> theirs = childStudent("Zeynep", "Arslan");
        createStudent(other.owner(), other, theirs);
        String url = studentsUrl(org) + "/counts";

        assertThat(code(call(org.owner(), "GET", url + "?courseId=" + foreignCourse, null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", url, null), 200), "$.total")).isZero(); // the other kurum's student is not counted
        assertThat(code(call(other.owner(), "GET", url, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(plainUser(), "GET", url, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", url, null), 403)).isEqualTo("FORBIDDEN");
    }

    // ---------------------------------------------------------------- create with options per course

    @Test
    void createWithCoursesTakesStartDateFirstDuesPeriodAndKeepDiscountedPricePerCourse() throws Exception {
        Org org = org();
        String discounted = paidCourse(org, true);
        String plain = paidCourse(org, false);
        String legacy = paidCourse(org, true);
        LocalDate today = LocalDate.now();
        Map<String, Object> body = adultStudent("Ece", "Yilmaz");
        body.put("courses", List.of(
                Map.of("courseId", discounted, "startDate", today.minusDays(20).toString(), "firstDuesPeriodStart", today.withDayOfMonth(1).toString(),
                        "keepDiscountedPrice", true),
                Map.of("courseId", plain, "startDate", today.plusDays(5).toString())));
        body.put("courseIds", List.of(legacy, plain)); // the old shape still works; an id that is also in courses takes the entry of courses

        String created = createStudent(org.owner(), org, body);
        String id = read(created, "$.id");
        assertThat(JsonPath.<List<?>>read(created, "$.enrolments")).hasSize(3);
        assertThat(enrolmentRows(org)).isEqualTo(3);
        assertThat(personalAmount(id, discounted)).isEqualByComparingTo("150");
        assertThat(personalAmount(id, plain)).isNull();
        assertThat(personalAmount(id, legacy)).isNull(); // courseIds alone never keeps a discount
        assertThat(jdbc.queryForObject("select start_date::text from course_enrolment where student_id = ?::uuid and course_id = ?::uuid", String.class,
                id, discounted)).isEqualTo(today.minusDays(20).toString());
        assertThat(jdbc.queryForObject("select start_date::text from course_enrolment where student_id = ?::uuid and course_id = ?::uuid", String.class,
                id, plain)).isEqualTo(today.plusDays(5).toString());
        assertThat(jdbc.queryForObject("select start_date::text from course_enrolment where student_id = ?::uuid and course_id = ?::uuid", String.class,
                id, legacy)).isEqualTo(today.toString());
        assertThat(jdbc.queryForObject("select first_dues_period_start::text from course_enrolment where student_id = ?::uuid and course_id = ?::uuid",
                String.class, id, discounted)).isEqualTo(today.withDayOfMonth(1).toString());
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid and details::text like '%keptDiscountedPrice%'",
                Integer.class, org.providerId())).isEqualTo(1);
    }

    @Test
    void oneBadCourseSavesNothing() throws Exception {
        Org org = org();
        String discounted = paidCourse(org, true);
        String noDiscount = paidCourse(org, false);
        Map<String, Object> keepWithoutDiscount = adultStudent("Ece", "Yilmaz");
        keepWithoutDiscount.put("courses", List.of(Map.of("courseId", discounted, "keepDiscountedPrice", true),
                Map.of("courseId", noDiscount, "keepDiscountedPrice", true)));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), keepWithoutDiscount), 409)).isEqualTo("NO_ACTIVE_DISCOUNT");

        Map<String, Object> badDate = adultStudent("Mert", "Kaya");
        badDate.put("courses", List.of(Map.of("courseId", discounted), Map.of("courseId", noDiscount, "startDate", "1990-01-01")));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), badDate), 400)).isEqualTo("INVALID_START_DATE");

        Map<String, Object> badDues = adultStudent("Ada", "Demir");
        badDues.put("courses", List.of(Map.of("courseId", discounted, "firstDuesPeriodStart", "1990-01-01")));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), badDues), 400)).isEqualTo("INVALID_FIRST_DUES_PERIOD");

        Map<String, Object> twice = adultStudent("Can", "Aydin");
        twice.put("courses", List.of(Map.of("courseId", discounted), Map.of("courseId", discounted, "startDate", LocalDate.now().toString())));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), twice), 400)).isEqualTo("DUPLICATE_COURSE");

        Map<String, Object> missingId = adultStudent("Eda", "Sahin");
        missingId.put("courses", List.of(Map.of("startDate", LocalDate.now().toString())));
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), missingId), 400)).isEqualTo("VALIDATION_FAILED");

        assertThat(studentRows(org)).isZero();
        assertThat(enrolmentRows(org)).isZero();
    }

    @Test
    void aFullCourseOrAForeignCourseInTheListSavesNothingAndTooManyCoursesAreRefused() throws Exception {
        Org org = org();
        Org other = org();
        String open = paidCourse(org, false);
        String full = course(org, "SPORTS", b -> {
            b.put("capacity", 1);
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        createStudent(org.owner(), org, withCourses(adultStudent("Taken", "Place"), List.of(Map.of("courseId", full))));
        int before = studentRows(org);

        assertThat(code(call(org.owner(), "POST", studentsUrl(org), withCourses(adultStudent("Ece", "Yilmaz"),
                List.of(Map.of("courseId", open), Map.of("courseId", full)))), 409)).isEqualTo("COURSE_FULL");
        String foreign = course(other, "SPORTS", null);
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), withCourses(adultStudent("Mert", "Kaya"),
                List.of(Map.of("courseId", open), Map.of("courseId", foreign)))), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(studentRows(org)).isEqualTo(before);
        assertThat(openEnrolments(open)).isZero();

        // 15 entries in courses plus 10 other ids in courseIds is more than 20 courses together.
        List<Map<String, Object>> many = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            many.add(Map.of("courseId", java.util.UUID.randomUUID().toString()));
        }
        for (int i = 0; i < 10; i++) {
            ids.add(java.util.UUID.randomUUID().toString());
        }
        Map<String, Object> tooMany = withCourses(adultStudent("Eda", "Sahin"), many);
        tooMany.put("courseIds", ids);
        assertThat(code(call(org.owner(), "POST", studentsUrl(org), tooMany), 400)).isEqualTo("TOO_MANY_COURSES");
        assertThat(studentRows(org)).isEqualTo(before);
    }

    private static Map<String, Object> withCourses(Map<String, Object> student, List<Map<String, Object>> courses) {
        student.put("courses", courses);
        return student;
    }

    // ---------------------------------------------------------------- the course price on the enrolment

    @Test
    void anEnrolmentCarriesTheCoursePriceCurrencyPeriodAndDiscount() throws Exception {
        Org org = org();
        String paid = paidCourse(org, true);
        String free = course(org, "SPORTS", b -> {
            b.put("ageMin", 5);
            b.put("ageMax", 80);
        });
        String student = read(createStudent(org.owner(), org, withCourses(adultStudent("Ece", "Yilmaz"),
                List.of(Map.of("courseId", paid), Map.of("courseId", free)))), "$.id");

        String detail = getStudent(org.owner(), org, student);
        List<Map<String, Object>> rows = JsonPath.read(detail, "$.enrolments");
        Map<String, Object> paidRow = rows.stream().filter(r -> paid.equals(r.get("courseId"))).findFirst().orElseThrow();
        Map<String, Object> freeRow = rows.stream().filter(r -> free.equals(r.get("courseId"))).findFirst().orElseThrow();
        assertThat(paidRow.get("courseFree")).isEqualTo(false);
        assertThat(new BigDecimal(paidRow.get("coursePriceAmount").toString())).isEqualByComparingTo("200");
        assertThat(paidRow.get("courseCurrency")).isEqualTo(jdbc.queryForObject("select currency from course where id = ?::uuid", String.class, paid));
        assertThat(paidRow.get("courseBillingPeriod")).isEqualTo("MONTHLY");
        assertThat(new BigDecimal(paidRow.get("courseDiscountedPriceAmount").toString())).isEqualByComparingTo("150");
        assertThat(paidRow.get("courseHasActiveDiscount")).isEqualTo(true);
        assertThat(freeRow.get("courseFree")).isEqualTo(true);
        assertThat(freeRow.get("coursePriceAmount")).isNull();
        assertThat(freeRow.get("courseHasActiveDiscount")).isEqualTo(false);

        // The same fields come with the enrolment answers.
        String second = read(createStudent(org.owner(), org, adultStudent("Mert", "Kaya")), "$.id");
        String enrolled = ok(call(org.owner(), "POST", studentsUrl(org) + "/" + second + "/enrolments", Map.of("courseId", paid)), 201);
        assertThat(new BigDecimal(read(enrolled, "$.coursePriceAmount"))).isEqualByComparingTo("200");
        assertThat(read(enrolled, "$.courseBillingPeriod")).isEqualTo("MONTHLY");
        assertThat(read(enrolled, "$.courseHasActiveDiscount")).isEqualTo("true");
    }
}
