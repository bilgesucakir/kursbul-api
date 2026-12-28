package com.kursbul.api.dues;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.dues.DuesPaymentEntity;
import com.kursbul.api.util.dues.DuesRules;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.entity.dues.enums.DuesSkipReason;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Dues additions (doc 33): old records of a course that became free stay readable, the documented skip reason, a label per period on the multi-period
 * route, the totals per course and the paid-until / overdue view.
 */
class DuesGapsTest extends DuesTestBase {

    private static final ZoneId ISTANBUL = ZoneId.of("Europe/Istanbul");

    private String statusUrl(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/dues/status";
    }

    private static LocalDate today() {
        return LocalDate.now(ISTANBUL);
    }

    private static LocalDate monthStart(int monthsFromNow) {
        return today().withDayOfMonth(1).plusMonths(monthsFromNow);
    }

    // ---------------------------------------------------------------- a course that became free

    @Test
    void aCourseThatBecameFreeStillListsItsOldRecordsButRefusesNewOnes() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        enrol(ece, course, "2026-01-01", null);
        enrol(mert, course, "2026-01-01", null);
        record(org.owner(), org, course, rec(ece, "2026-09-01", null));
        String oct = read(record(org.owner(), org, course, rec(ece, "2026-10-01", null)), "$.id");
        record(org.owner(), org, course, rec(mert, "2026-10-01", "80"));
        ok(call(org.owner(), "POST", url(org, course) + "/" + oct + "/cancel", Map.of("version", 0, "reason", "yanlış")), 200);
        // A yearly record made while the course was yearly (the snapshot stays on the record).
        jdbc.update("update course set billing_period = 'YEARLY', price_amount = 1200 where id = ?::uuid", course);
        String yearly = read(record(org.owner(), org, course, rec(ece, "2026-03-01", null)), "$.id");
        // The course becomes free: no price and no billing period any more.
        jdbc.update("update course set is_free = true, price_amount = null, billing_period = null where id = ?::uuid", course);

        // Without a period: every record, newest period first, cancelled ones too; nothing is "not recorded" on a free course.
        String json = ok(call(org.staff(), "GET", url(org, course), null), 200);
        assertThat(read(json, "$.courseFree")).isEqualTo("true");
        assertThat(JsonPath.<Object>read(json, "$.billingPeriod")).isNull();
        assertThat(JsonPath.<Object>read(json, "$.priceAmount")).isNull();
        assertThat(JsonPath.<Object>read(json, "$.reference")).isNull();
        assertThat(list(json, "$.notRecorded")).isEmpty();
        assertThat(list(json, "$.records[*].periodStart")).containsExactly("2026-10-01", "2026-10-01", "2026-09-01", "2026-03-01");
        assertThat(list(json, "$.records[*].status")).containsExactlyInAnyOrder("CANCELLED", "RECORDED", "RECORDED", "RECORDED");
        assertThat(JsonPath.<Integer>read(json, "$.recordedCount")).isEqualTo(3);
        assertThat(dec(json, "$.recordedTotal")).isEqualByComparingTo("1380"); // 100 + 80 + 1200, the cancelled one is out

        // With a period: the records whose own period holds the date, by the billing period they were made with.
        json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-10-17", null), 200);
        assertThat(list(json, "$.records[*].periodStart")).containsExactlyInAnyOrder("2026-10-01", "2026-10-01", "2026-03-01"); // two monthly + the year Mar 2026 - Feb 2027
        assertThat(read(json, "$.reference")).isEqualTo("2026-10-17");
        json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-09-30", null), 200);
        assertThat(list(json, "$.records[*].id")).hasSize(2).contains(yearly);
        assertThat(list(json, "$.records")).hasSize(2);
        json = ok(call(org.owner(), "GET", url(org, course) + "?period=2025-06-01", null), 200);
        assertThat(list(json, "$.records")).isEmpty();
        assertThat(read(json, "$.courseFree")).isEqualTo("true");

        // One record, the history and the totals keep working too.
        ok(call(org.owner(), "GET", url(org, course) + "/" + oct, null), 200);
        ok(call(org.owner(), "GET", studentsUrl(org) + "/" + ece + "/dues", null), 200);

        // New records stay refused.
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(ece, "2026-11-01", null)), 400)).isEqualTo("DUES_COURSE_FREE");
        assertThat(code(call(org.owner(), "POST", url(org, course) + "/bulk", Map.of("studentIds", List.of(ece), "period", "2026-11-01")), 400)).isEqualTo("DUES_COURSE_FREE");
        assertThat(code(call(org.owner(), "POST", url(org, course) + "/multi-period", Map.of("studentId", ece, "periods", List.of("2026-11-01"))), 400))
                .isEqualTo("DUES_COURSE_FREE");
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);

        // Access is unchanged: another kurum and an admin are refused, a foreign course is 404.
        assertThat(code(call(other.owner(), "GET", url(org, course), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", url(org, course), null), 403)).isEqualTo("FORBIDDEN");
        String foreignFree = course(other, "SPORTS", b -> { b.put("ageMin", 5); b.put("ageMax", 80); });
        assertThat(code(call(org.owner(), "GET", url(org, foreignFree), null), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- the skip reason

    @Test
    void theSkipReasonIsADocumentedEnumWithAStableJsonValue() throws Exception {
        assertThat(Arrays.stream(DuesSkipReason.values()).map(Enum::name)).containsExactly("ALREADY_RECORDED");
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(ece, course, "2026-01-01", null);
        record(org.owner(), org, course, rec(ece, "2026-10-01", null));
        String json = ok(call(org.owner(), "POST", url(org, course) + "/bulk", Map.of("studentIds", List.of(ece), "period", "2026-10-01")), 200);
        assertThat(json).contains("\"reason\":\"ALREADY_RECORDED\"");
        assertThat(list(json, "$.records")).isEmpty();
    }

    // ---------------------------------------------------------------- a label per period

    @Test
    void multiPeriodTakesALabelPerPeriodForATermCourse() throws Exception {
        Org org = org();
        String term = paid(org, "PER_TERM", "500");
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(ece, term, "2026-01-01", null);
        String multi = url(org, term) + "/multi-period";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("studentId", ece);
        body.put("periods", List.of("2027-02-01", "2026-09-14", "2026-12-01")); // not in order on purpose: the labels travel with their periods
        body.put("periodLabels", java.util.Arrays.asList("  Bahar dönemi ", "Güz dönemi", null));
        body.put("paidOn", "2026-09-01");
        String json = ok(call(org.owner(), "POST", multi, body), 201);
        assertThat(list(json, "$[*].periodStart")).containsExactly("2026-09-14", "2026-12-01", "2027-02-01");
        assertThat(list(json, "$[*].periodLabel")).containsExactly("Güz dönemi", null, "Bahar dönemi");
        assertThat(jdbc.queryForObject("select period_label from dues_payment where course_id = ?::uuid and period_start = '2026-09-14'", String.class, term))
                .isEqualTo("Güz dönemi");

        // The labels must line up with the periods and stay within 60 characters; nothing is saved then.
        Map<String, Object> bad = new LinkedHashMap<>(body);
        bad.put("periods", List.of("2027-06-01", "2027-09-01"));
        bad.put("periodLabels", List.of("Yaz"));
        assertThat(code(call(org.owner(), "POST", multi, bad), 400)).isEqualTo("VALIDATION_FAILED");
        bad.put("periodLabels", java.util.Arrays.asList("x".repeat(61), null));
        assertThat(code(call(org.owner(), "POST", multi, bad), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(duesCount(term, "RECORDED")).isEqualTo(3);
        // Without labels nothing changes (the existing request still works).
        Map<String, Object> plain = new LinkedHashMap<>();
        plain.put("studentId", ece);
        plain.put("periods", List.of("2027-06-01"));
        json = ok(call(org.owner(), "POST", multi, plain), 201);
        assertThat(list(json, "$[*].periodLabel")).containsExactly((String) null);

        // Another billing period keeps no label, as on the single record.
        String monthly = paid(org, "MONTHLY", "100");
        enrol(ece, monthly, "2026-01-01", null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("studentId", ece);
        m.put("periods", List.of("2026-10-01"));
        m.put("periodLabels", List.of("Güz dönemi"));
        m.put("paidOn", "2026-10-02");
        json = ok(call(org.owner(), "POST", url(org, monthly) + "/multi-period", m), 201);
        assertThat(list(json, "$[*].periodLabel")).containsExactly((String) null);
    }

    // ---------------------------------------------------------------- totals per course

    @Test
    void theTotalsAreAlsoSplitPerCourseAndAddUp() throws Exception {
        Org org = org();
        String yoga = paid(org, "MONTHLY", "100");
        String bale = paid(org, "MONTHLY", "200");
        String empty = paid(org, "MONTHLY", "300");
        jdbc.update("update course set name = 'Yoga' where id = ?::uuid", yoga);
        jdbc.update("update course set name = 'Bale' where id = ?::uuid", bale);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        for (String c : List.of(yoga, bale, empty)) {
            enrol(ece, c, "2026-01-01", null);
            enrol(mert, c, "2026-01-01", null);
        }
        record(org.owner(), org, yoga, rec(ece, "2026-09-01", null));
        record(org.owner(), org, yoga, rec(mert, "2026-09-01", "50"));
        String cancelled = read(record(org.owner(), org, yoga, rec(mert, "2026-10-01", null)), "$.id");
        record(org.owner(), org, bale, rec(ece, "2026-09-01", null));
        ok(call(org.owner(), "POST", url(org, yoga) + "/" + cancelled + "/cancel", Map.of("version", 0, "reason", "x")), 200);

        String base = "/api/v1/providers/" + org.providerId() + "/dues/totals?from=2026-11-01&to=2026-11-30";
        String json = ok(call(org.staff(), "GET", base, null), 200);
        assertThat(list(json, "$.courses[*].courseName")).containsExactly("Bale", "Yoga"); // by name; the course without records is not listed
        assertThat(list(json, "$.courses[*].courseId")).containsExactly(bale, yoga);
        assertThat(JsonPath.<List<Integer>>read(json, "$.courses[*].count")).containsExactly(1, 2);
        assertThat(dec(json, "$.courses[0].total")).isEqualByComparingTo("200");
        assertThat(dec(json, "$.courses[1].total")).isEqualByComparingTo("150");
        assertThat(JsonPath.<Integer>read(json, "$.totalCount")).isEqualTo(3);
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("350");

        json = ok(call(org.owner(), "GET", base + "&courseId=" + yoga, null), 200);
        assertThat(list(json, "$.courses[*].courseId")).containsExactly(yoga);
        assertThat(JsonPath.<Integer>read(json, "$.totalCount")).isEqualTo(2);
        json = ok(call(org.owner(), "GET", base + "&courseId=" + empty, null), 200);
        assertThat(list(json, "$.courses")).isEmpty();
        // Nothing paid in the range: an empty list.
        json = ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/dues/totals?from=2020-01-01&to=2020-01-31", null), 200);
        assertThat(list(json, "$.courses")).isEmpty();
    }

    // ---------------------------------------------------------------- the students with their periods (payment entry)

    private List<Object> periods(String json, String studentId, String filter) {
        return JsonPath.read(json, "$.students[?(@.studentId=='" + studentId + "')].periods[" + filter + "].start");
    }

    @Test
    void theStudentsViewListsEachStudentsOwnPeriodsAndWhichArePaid() throws Exception {
        Org org = org();
        Org other = org();
        String monthly = paid(org, "MONTHLY", "100");
        String yearly = paid(org, "YEARLY", "1200");
        String term = paid(org, "PER_TERM", "500");
        String once = paid(org, "ONE_TIME", "300");
        String free = course(org, "SPORTS", b -> { b.put("ageMin", 5); b.put("ageMax", 80); });
        String cem = student(org.owner(), org, "Cem", "Demir");
        String ali = student(org.owner(), org, "Ali", "Veli");
        String ender = student(org.owner(), org, "Ender", "Ucar");
        enrol(cem, monthly, monthStart(-3).toString(), null, monthStart(-2).toString(), "80");
        enrol(ali, monthly, monthStart(-40).toString(), null);
        enrol(ender, monthly, monthStart(-3).toString(), monthStart(-1).minusDays(1).toString());
        String march = read(record(org.owner(), org, monthly, rec(cem, monthStart(-1).toString(), null)), "$.id");
        String mistake = read(record(org.owner(), org, monthly, rec(cem, monthStart(0).toString(), null)), "$.id");
        ok(call(org.owner(), "POST", url(org, monthly) + "/" + mistake + "/cancel", Map.of("version", 0, "reason", "x")), 200);

        String all = ok(call(org.staff(), "GET", url(org, monthly) + "/students", null), 200);
        assertThat(JsonPath.<List<String>>read(all, "$.students[*].firstName")).containsExactly("Ali", "Cem", "Ender");
        assertThat(JsonPath.<String>read(all, "$.today")).isEqualTo(today().toString());
        // Cem: from the first aidat month (not the enrolment) to 11 months ahead; only last month is paid, a cancelled record is not.
        assertThat(periods(all, cem, "*")).hasSize(14).startsWith(monthStart(-2).toString(), monthStart(-1).toString(), monthStart(0).toString()).endsWith(monthStart(11).toString());
        assertThat(periods(all, cem, "?(@.paid != null)")).containsExactly(monthStart(-1).toString());
        assertThat(JsonPath.<List<String>>read(all, "$.students[1].periods[?(@.paid != null)].paid.duesId")).containsExactly(march);
        assertThat(dec(all, "$.students[1].amount")).isEqualByComparingTo("80");
        assertThat(periods(all, ali, "*")).hasSize(36).startsWith(monthStart(-24).toString());
        assertThat(periods(all, ender, "*")).containsExactly(monthStart(-3).toString(), monthStart(-2).toString());

        // Yearly: the student's own twelve months; a record that starts in another month still covers the period it overlaps.
        enrol(ali, yearly, monthStart(-14).toString(), null);
        String y = ok(call(org.owner(), "GET", url(org, yearly) + "/students", null), 200);
        assertThat(periods(y, ali, "*")).containsExactly(monthStart(-14).toString(), monthStart(-2).toString(), monthStart(10).toString());
        record(org.owner(), org, yearly, rec(ali, monthStart(-2).toString(), null));
        assertThat(periods(ok(call(org.owner(), "GET", url(org, yearly) + "/students", null), 200), ali, "?(@.paid != null)")).containsExactly(monthStart(-2).toString());

        // A term: the chosen date and what is recorded; one-time: a single period without a date.
        enrol(ali, term, "2026-01-01", null);
        record(org.owner(), org, term, rec(ali, "2026-02-02", null));
        String t = ok(call(org.owner(), "GET", url(org, term) + "/students?period=2026-09-14", null), 200);
        assertThat(periods(t, ali, "*")).containsExactly("2026-02-02", "2026-09-14");
        enrol(ali, once, "2026-01-01", null);
        String o = ok(call(org.owner(), "GET", url(org, once) + "/students", null), 200);
        assertThat(JsonPath.<Integer>read(o, "$.students[0].periods.length()")).isEqualTo(1);
        assertThat(JsonPath.<Object>read(o, "$.students[0].periods[0].start")).isNull();

        String f = ok(call(org.owner(), "GET", url(org, free) + "/students", null), 200);
        assertThat(JsonPath.<Boolean>read(f, "$.courseFree")).isTrue();
        assertThat(code(call(org.owner(), "GET", url(org, paid(other, "MONTHLY", "100")) + "/students", null), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- paid until and overdue

    private Map<String, Object> row(String json, String studentId) {
        List<Map<String, Object>> rows = JsonPath.read(json, "$.items[?(@.studentId=='" + studentId + "')]");
        assertThat(rows).as("row of " + studentId).hasSize(1);
        return rows.get(0);
    }

    @Test
    void thePaidUntilViewListsActiveStudentsWithTheLatestPeriodAndWhetherTodaysPeriodIsRecorded() throws Exception {
        Org org = org();
        Org other = org();
        String monthly = paid(org, "MONTHLY", "100");
        String yearly = paid(org, "YEARLY", "1200");
        String term = paid(org, "PER_TERM", "500");
        String once = paid(org, "ONE_TIME", "300");
        String free = course(org, "SPORTS", b -> { b.put("ageMin", 5); b.put("ageMax", 80); });
        LocalDate thisMonth = monthStart(0);
        LocalDate lastMonth = monthStart(-1);
        LocalDate nextMonth = monthStart(1);
        String longAgo = monthStart(-5).toString();

        String ali = student(org.owner(), org, "Ali", "Veli");       // paid this and last month
        String bora = student(org.owner(), org, "Bora", "Kaya");     // paid last month only
        String cem = student(org.owner(), org, "Cem", "Demir");      // never paid
        String dilek = student(org.owner(), org, "Dilek", "Acar");   // her first aidat period is next month
        String ece = student(org.owner(), org, "Ece", "Yilmaz");     // paid next month in advance, not this one
        String ender = student(org.owner(), org, "Ender", "Ucar");   // enrolment ended yesterday
        String pasif = student(org.owner(), org, "Pasif", "Kisi");   // passive
        for (String s : List.of(ali, bora, cem, ece, ender, pasif)) {
            enrol(s, monthly, longAgo, s.equals(ender) ? today().minusDays(1).toString() : null);
        }
        enrol(dilek, monthly, longAgo, null, nextMonth.toString(), null);
        jdbc.update("update student set status = 'PASSIVE' where id = ?::uuid", pasif);
        record(org.owner(), org, monthly, rec(ali, thisMonth.toString(), null));
        record(org.owner(), org, monthly, rec(ali, lastMonth.toString(), null));
        record(org.owner(), org, monthly, rec(bora, lastMonth.toString(), null));
        record(org.owner(), org, monthly, rec(ece, nextMonth.toString(), null));
        // A cancelled record does not count as paid.
        String mistake = read(record(org.owner(), org, monthly, rec(cem, thisMonth.toString(), null)), "$.id");
        ok(call(org.owner(), "POST", url(org, monthly) + "/" + mistake + "/cancel", Map.of("version", 0, "reason", "x")), 200);

        String fatma = student(org.owner(), org, "Fatma", "Kurt");   // yearly, paid
        String gul = student(org.owner(), org, "Gul", "Sen");        // yearly, not paid
        enrol(fatma, yearly, monthStart(-3).toString(), null);
        enrol(gul, yearly, monthStart(-3).toString(), null);
        record(org.owner(), org, yearly, rec(fatma, monthStart(-3).toString(), null));
        String hakan = student(org.owner(), org, "Hakan", "Tas");    // per term
        enrol(hakan, term, "2026-01-01", null);
        record(org.owner(), org, term, rec(hakan, "2026-09-14", null));
        String ismail = student(org.owner(), org, "Ismail", "Er");   // one-time
        String jale = student(org.owner(), org, "Jale", "Bal");
        enrol(ismail, once, longAgo, null);
        enrol(jale, once, longAgo, null);
        record(org.owner(), org, once, rec(jale, null, null));
        enrol(ali, free, longAgo, null); // a free course has no aidat: never listed

        String all = ok(call(org.owner(), "GET", statusUrl(org) + "?size=100", null), 200);
        // 5 monthly (ali, bora, cem, dilek, ece) + 2 yearly + 1 term + 2 one-time; not the ended, passive or free ones.
        assertThat(JsonPath.<Integer>read(all, "$.totalElements")).isEqualTo(10);

        Map<String, Object> r = row(all, ali);
        assertThat(r.get("courseId")).isEqualTo(monthly);
        assertThat(r.get("billingPeriod")).isEqualTo("MONTHLY");
        assertThat(r.get("overdue")).isEqualTo(false);
        assertThat(r.get("currentPeriodStart")).isEqualTo(thisMonth.toString());
        assertThat(r.get("currentPeriodEnd")).isEqualTo(thisMonth.plusMonths(1).minusDays(1).toString());
        assertThat(r.get("lastPaidPeriodStart")).isEqualTo(thisMonth.toString());
        assertThat(r.get("paidUntil")).isEqualTo(thisMonth.plusMonths(1).minusDays(1).toString());
        assertThat(r.get("lastPaidOn")).isEqualTo("2026-11-02");
        assertThat(r.get("firstName")).isEqualTo("Ali");

        r = row(all, bora);
        assertThat(r.get("overdue")).isEqualTo(true);
        assertThat(r.get("lastPaidPeriodStart")).isEqualTo(lastMonth.toString());
        assertThat(r.get("paidUntil")).isEqualTo(thisMonth.minusDays(1).toString());
        r = row(all, cem); // the cancelled record is not paid
        assertThat(r.get("overdue")).isEqualTo(true);
        assertThat(r.get("lastPaidPeriodStart")).isNull();
        assertThat(r.get("paidUntil")).isNull();
        assertThat(r.get("lastPaidOn")).isNull();
        r = row(all, dilek); // her first period has not started
        assertThat(r.get("overdue")).isEqualTo(false);
        assertThat(r.get("currentPeriodStart")).isNull();
        r = row(all, ece); // paid in advance, but today's month is open: overdue, and paid until next month's end
        assertThat(r.get("overdue")).isEqualTo(true);
        assertThat(r.get("paidUntil")).isEqualTo(nextMonth.plusMonths(1).minusDays(1).toString());

        r = row(all, fatma);
        assertThat(r.get("billingPeriod")).isEqualTo("YEARLY");
        assertThat(r.get("overdue")).isEqualTo(false);
        assertThat(r.get("currentPeriodStart")).isEqualTo(monthStart(-3).toString());
        assertThat(r.get("currentPeriodEnd")).isEqualTo(monthStart(-3).plusMonths(12).minusDays(1).toString());
        assertThat(r.get("paidUntil")).isEqualTo(monthStart(-3).plusMonths(12).minusDays(1).toString());
        assertThat(row(all, gul).get("overdue")).isEqualTo(true);

        r = row(all, hakan); // a term is recorded for this enrolment
        assertThat(r.get("overdue")).isEqualTo(false);
        assertThat(r.get("lastPaidPeriodStart")).isEqualTo("2026-09-14");
        assertThat(r.get("paidUntil")).isEqualTo("2026-09-14");
        assertThat(r.get("currentPeriodStart")).isNull();

        assertThat(row(all, ismail).get("overdue")).isEqualTo(true);
        r = row(all, jale);
        assertThat(r.get("overdue")).isEqualTo(false);
        assertThat(r.get("lastPaidPeriodStart")).isNull(); // a one-time record has no period
        assertThat(r.get("paidUntil")).isNull();
        assertThat(r.get("lastPaidOn")).isEqualTo("2026-11-02");

        // Sorted by course name and then by student name.
        List<String> courseIds = JsonPath.read(all, "$.items[*].courseId");
        assertThat(java.util.stream.IntStream.range(1, courseIds.size()).filter(i -> !courseIds.get(i).equals(courseIds.get(i - 1))).count()).isEqualTo(3); // four courses, each one block
        assertThat(JsonPath.<List<String>>read(ok(call(org.staff(), "GET", statusUrl(org) + "?courseId=" + monthly + "&size=100", null), 200), "$.items[*].firstName"))
                .containsExactly("Ali", "Bora", "Cem", "Dilek", "Ece");

        // The sort whitelist; a row without paidUntil (cem never paid, dilek not yet) is last in both directions.
        assertThat(statusNames(org, monthly, "NAME_DESC")).containsExactly("Ece", "Dilek", "Cem", "Bora", "Ali");
        assertThat(statusNames(org, monthly, "PAID_UNTIL_ASC")).containsExactly("Bora", "Ali", "Ece", "Cem", "Dilek");
        assertThat(statusNames(org, monthly, "PAID_UNTIL_DESC")).containsExactly("Ece", "Ali", "Bora", "Cem", "Dilek");
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", statusUrl(org) + "?sort=NAME_ASC&size=100", null), 200), "$.items[*].firstName"))
                .containsExactly("Ali", "Bora", "Cem", "Dilek", "Ece", "Fatma", "Gul", "Hakan", "Ismail", "Jale");
        assertThat(ok(call(org.owner(), "GET", statusUrl(org) + "?sort=COURSE_ASC&size=100", null), 200)).isEqualTo(all);
        assertThat(code(call(org.owner(), "GET", statusUrl(org) + "?sort=NOTE", null), 400)).isEqualTo("INVALID_REQUEST");

        // overdueOnly keeps overdue == true: bora, cem, ece, gul, ismail.
        String overdue = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true&size=100", null), 200);
        assertThat(JsonPath.<List<String>>read(overdue, "$.items[*].studentId")).containsExactlyInAnyOrder(bora, cem, ece, gul, ismail);
        overdue = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true&courseId=" + monthly, null), 200);
        assertThat(JsonPath.<List<String>>read(overdue, "$.items[*].studentId")).containsExactlyInAnyOrder(bora, cem, ece);

        assertThat(JsonPath.<Integer>read(overdue, "$.overdueStudentCount")).isEqualTo(3);
        assertThat(dec(overdue, "$.overdueAmount")).isEqualByComparingTo("300");
        assertThat(list(ok(call(org.owner(), "GET", statusUrl(org) + "?q=ca ka", null), 200), "$.items")).isEmpty();
        assertThat(list(ok(call(org.owner(), "GET", statusUrl(org) + "?q=BORA ka", null), 200), "$.items[*].firstName")).containsExactly("Bora");
        assertThat(JsonPath.<List<Number>>read(ok(call(org.owner(), "GET", statusUrl(org) + "?sort=AMOUNT_DESC&size=3", null), 200), "$.items[*].amount").stream()
                .map(Number::intValue)).containsExactly(1200, 1200, 500);

        // Paging.
        String page = ok(call(org.owner(), "GET", statusUrl(org) + "?size=4&page=2", null), 200);
        assertThat(JsonPath.<Integer>read(page, "$.items.length()")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(page, "$.totalPages")).isEqualTo(3);
        assertThat(call(org.owner(), "GET", statusUrl(org) + "?size=101", null).getResponse().getStatus()).isEqualTo(400);

        // Recording the month of today clears the overdue flag.
        record(org.owner(), org, monthly, rec(bora, thisMonth.toString(), null));
        assertThat(row(ok(call(org.owner(), "GET", statusUrl(org) + "?size=100", null), 200), bora).get("overdue")).isEqualTo(false);

        // Access: foreign course 404, other kurum and admin 403, anonymous 401, the other kurum sees only its own (here: nothing).
        String foreign = paid(other, "MONTHLY", "100");
        assertThat(code(call(org.owner(), "GET", statusUrl(org) + "?courseId=" + foreign, null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(call(other.owner(), "GET", statusUrl(org), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", statusUrl(org), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(call(null, "GET", statusUrl(org), null).getResponse().getStatus()).isEqualTo(401);
        String foreignRows = ok(call(other.owner(), "GET", statusUrl(other), null), 200);
        assertThat(JsonPath.<Integer>read(foreignRows, "$.totalElements")).isZero();
        assertThat(foreignRows).doesNotContain("Veli");
        assertThat(code(call(org.owner(), "GET", statusUrl(org) + "?courseId=" + UUID.randomUUID(), null), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- the list of payments

    @Test
    void theListOfPaymentsFiltersSortsPagesAndSumsEveryMatch() throws Exception {
        Org org = org();
        Org other = org();
        String monthly = paid(org, "MONTHLY", "100");
        String once = paid(org, "ONE_TIME", "300");
        String isik = student(org.owner(), org, "Işık", "Yilmaz");
        String bora = student(org.owner(), org, "Bora", "Kaya");
        for (String s : List.of(isik, bora)) {
            enrol(s, monthly, "2026-01-01", null);
            enrol(s, once, "2026-01-01", null);
        }
        record(org.owner(), org, monthly, paidOn(isik, "2026-09-01", null, "2026-09-03"));
        record(org.owner(), org, monthly, paidOn(isik, "2026-10-01", "80", "2026-10-05"));
        record(org.owner(), org, monthly, paidOn(bora, "2026-10-01", null, "2026-10-31"));
        record(org.owner(), org, once, paidOn(bora, null, null, "2026-10-05"));
        String wrong = read(record(org.owner(), org, monthly, rec(bora, "2026-09-01", null)), "$.id");
        ok(call(org.owner(), "POST", url(org, monthly) + "/" + wrong + "/cancel", Map.of("version", 0, "reason", "x")), 200);

        String base = "/api/v1/providers/" + org.providerId() + "/dues/records";
        String json = ok(call(org.staff(), "GET", base, null), 200);
        // Newest payment first, then by name; the cancelled one is left out.
        assertThat(list(json, "$.items[*].firstName")).containsExactly("Bora", "Bora", "Işık", "Işık");
        assertThat(list(json, "$.items[*].paidOn")).containsExactly("2026-10-31", "2026-10-05", "2026-10-05", "2026-09-03");
        assertThat(JsonPath.<Integer>read(json, "$.totalElements")).isEqualTo(4);
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("580");

        assertThat(list(ok(call(org.owner(), "GET", base + "?sort=PAID_ON_ASC", null), 200), "$.items[*].paidOn"))
                .containsExactly("2026-09-03", "2026-10-05", "2026-10-05", "2026-10-31");
        assertThat(JsonPath.<List<Number>>read(ok(call(org.owner(), "GET", base + "?sort=AMOUNT_ASC", null), 200), "$.items[*].amount").stream().map(Number::intValue))
                .containsExactly(80, 100, 100, 300);
        assertThat(JsonPath.<List<Number>>read(ok(call(org.owner(), "GET", base + "?sort=AMOUNT_DESC", null), 200), "$.items[*].amount").stream().map(Number::intValue))
                .containsExactly(300, 100, 100, 80);
        assertThat(list(ok(call(org.owner(), "GET", base + "?sort=NAME_DESC", null), 200), "$.items[*].firstName")).containsExactly("Işık", "Işık", "Bora", "Bora");

        // The filters; the sum follows them, not the page.
        json = ok(call(org.owner(), "GET", base + "?q=ISIK&size=1&page=1", null), 200);
        assertThat(list(json, "$.items[*].periodStart")).containsExactly("2026-09-01");
        assertThat(JsonPath.<Integer>read(json, "$.totalPages")).isEqualTo(2);
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("180");
        // The payment date, both days included, whatever the billing period; each side may be open.
        json = ok(call(org.owner(), "GET", base + "?from=2026-10-05&to=2026-10-31", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.totalElements")).isEqualTo(3);
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("480");
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", base + "?from=2026-10-06&courseId=" + monthly, null), 200), "$.totalElements")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", base + "?to=2026-10-04", null), 200), "$.totalElements")).isEqualTo(1);
        json = ok(call(org.owner(), "GET", base + "?q=%25", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.totalElements")).isZero();
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("0");

        assertThat(code(call(org.owner(), "GET", base + "?from=2026-10-02&to=2026-10-01", null), 400)).isEqualTo("INVALID_PERIOD");
        assertThat(code(call(org.owner(), "GET", base + "?from=2026-13-01", null), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(code(call(org.owner(), "GET", base + "?sort=NOTE", null), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(code(call(org.owner(), "GET", base + "?courseId=" + paid(other, "MONTHLY", "100"), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(call(other.owner(), "GET", base, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", base, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(call(null, "GET", base, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(JsonPath.<Integer>read(ok(call(other.owner(), "GET", "/api/v1/providers/" + other.providerId() + "/dues/records", null), 200), "$.totalElements")).isZero();
    }

    @Test
    void aLatePaymentIsMarkedByThePaymentDaysElseByTheEndOfThePeriod() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String student = student(org.owner(), org, "Ada", "Örnek");
        enrol(student, course, "2026-08-01", null);
        Map<String, Object> inTime = rec(student, "2026-09-01", null);
        inTime.put("paidOn", "2026-09-20");
        Map<String, Object> late = rec(student, "2026-10-01", null);
        late.put("paidOn", "2026-11-01");
        record(org.owner(), org, course, inTime);
        record(org.owner(), org, course, late);
        String base = "/api/v1/providers/" + org.providerId() + "/dues/records?sort=PAID_ON_ASC";
        assertThat(JsonPath.<List<Boolean>>read(ok(call(org.owner(), "GET", base, null), 200), "$.items[*].paidLate")).containsExactly(false, true);
        ok(call(org.owner(), "PUT", url(org, course) + "/reminder", Map.of("startDay", 1, "endDay", 5)), 200);
        assertThat(JsonPath.<List<Boolean>>read(ok(call(org.owner(), "GET", base, null), 200), "$.items[*].paidLate")).containsExactly(true, true);
    }

    @Test
    void aTermStudentIsUnpaidUntilATermIsRecordedForTheEnrolment() throws Exception {
        Org org = org();
        String term = paid(org, "PER_TERM", "500");
        String lesson = lessons(org, "20"); // no program: no lesson to pay
        String ada = student(org.owner(), org, "Ada", "Kaya");
        String can = student(org.owner(), org, "Can", "Tas"); // came back: the term of the old enrolment does not count for the new one
        enrol(ada, term, "2026-01-01", null);
        enrol(ada, lesson, "2026-01-01", null);
        enrol(can, term, "2026-01-01", "2026-06-30");
        enrol(can, term, "2026-09-01", null);
        record(org.owner(), org, term, rec(can, "2026-02-01", null));

        String open = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true", null), 200);
        assertThat(list(open, "$.items[*].studentId")).containsExactly(ada, can);
        assertThat(list(open, "$.items[*].billingPeriod")).containsExactly("PER_TERM", "PER_TERM"); // no lesson, nothing unpaid
        assertThat(JsonPath.<List<Boolean>>read(open, "$.items[*].late")).containsExactly(false, false);
        assertThat(dec(open, "$.overdueAmount")).isEqualByComparingTo("1000");

        record(org.owner(), org, term, rec(ada, "2026-09-14", null));
        record(org.owner(), org, term, rec(can, "2026-09-14", null));
        assertThat(list(ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true", null), 200), "$.items")).isEmpty();
    }

    /** A per-lesson course with lessons on these weekdays (1 = Monday) and no first or last day. */
    private String lessons(Org org, String price, int... weekdays) throws Exception {
        String course = paid(org, "PER_SESSION", price);
        jdbc.update("update course set start_date = null, end_date = null where id = ?::uuid", course);
        jdbc.update("delete from course_schedule_slot where course_id = ?::uuid", course);
        for (int day : weekdays) {
            jdbc.update("insert into course_schedule_slot (id, course_id, day_of_week, start_time, end_time) values (gen_random_uuid(), ?::uuid, ?, '10:00', '11:00')", course, day);
        }
        return course;
    }

    private void mark(String course, LocalDate day, String student, boolean present) {
        String id = java.util.UUID.randomUUID().toString();
        jdbc.update("insert into attendance_session (id, course_id, held_at) values (?::uuid, ?::uuid, ?::timestamptz)", id, course, day + "T10:00:00+03:00");
        jdbc.update("insert into attendance_entry (session_id, student_id, present) values (?::uuid, ?::uuid, ?)", id, student, present);
    }

    @Test
    void aPastLessonWithoutAPaymentIsUnpaid() throws Exception {
        Org org = org();
        LocalDate today = LocalDate.now(DuesRules.ZONE);
        LocalDate first = today.minusDays(21); // the lessons are on this weekday: 21, 14 and 7 days ago, and today
        String course = lessons(org, "20", first.getDayOfWeek().getValue());
        String ada = student(org.owner(), org, "Ada", "Kaya");
        String can = student(org.owner(), org, "Can", "Tas");
        String ela = student(org.owner(), org, "Ela", "Uz");
        enrol(ada, course, first.toString(), null);
        enrol(can, course, first.toString(), null, null, "15");
        enrol(ela, course, today.minusDays(6).toString(), null); // joined after the last lesson
        mark(course, today.minusDays(14), ada, false);           // absent: not a lesson to pay
        mark(course, today.minusDays(10), ada, true);            // a lesson outside the program
        Map<String, Object> paid = rec(can, today.minusDays(7).toString(), null);
        paid.put("paidOn", today.minusDays(7).toString());
        String payment = read(record(org.owner(), org, course, paid), "$.id");

        String open = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true", null), 200);
        assertThat(list(open, "$.items[*].studentId")).containsExactly(ada, can);
        assertThat(JsonPath.<List<Integer>>read(open, "$.items[*].unpaidLessons")).containsExactly(3, 2);
        assertThat(list(open, "$.items[*].unpaidSince")).containsExactly(first.toString(), first.toString());
        assertThat(dec(open, "$.items[0].amount")).isEqualByComparingTo("20");
        assertThat(dec(open, "$.items[0].openAmount")).isEqualByComparingTo("60");
        assertThat(dec(open, "$.overdueAmount")).isEqualByComparingTo("90");
        String all = ok(call(org.owner(), "GET", statusUrl(org), null), 200);
        assertThat(JsonPath.<List<Boolean>>read(all, "$.items[*].overdue")).containsExactly(true, true, false);
        assertThat(JsonPath.<Object>read(all, "$.items[2].openAmount")).isNull();

        // The entry screen offers the same days, next to the chosen one (today).
        String entry = ok(call(org.owner(), "GET", url(org, course) + "/students", null), 200);
        assertThat(list(entry, "$.students[0].periods[*].start")).containsExactly(first.toString(), today.minusDays(10).toString(), today.minusDays(7).toString(), today.toString());
        assertThat(list(entry, "$.students[1].periods[?(@.paid != null)].start")).containsExactly(today.minusDays(7).toString());

        ok(call(org.owner(), "POST", url(org, course) + "/" + payment + "/cancel", Map.of("version", 0, "reason", "Yanlış")), 200);
        open = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true&sort=AMOUNT_DESC", null), 200);
        assertThat(JsonPath.<List<Integer>>read(open, "$.items[*].unpaidLessons")).containsExactly(3, 3); // a cancelled payment does not count
    }

    @Test
    void lessonsBeforeTheFirstPeriodOrOutsideTheCourseAreNotUnpaid() throws Exception {
        Org org = org();
        LocalDate today = LocalDate.now(DuesRules.ZONE);
        String course = lessons(org, "20", 1, 2, 3, 4, 5, 6, 7); // a lesson every day
        String ada = student(org.owner(), org, "Ada", "Kaya");
        String can = student(org.owner(), org, "Can", "Tas");
        enrol(ada, course, today.minusDays(30).toString(), null, today.minusDays(5).toString(), null);
        enrol(can, course, today.minusYears(3).toString(), null);
        String open = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true", null), 200);
        assertThat(JsonPath.<Integer>read(open, "$.items[0].unpaidLessons")).isEqualTo(5);
        assertThat(JsonPath.<String>read(open, "$.items[1].unpaidSince")).isEqualTo(today.minusMonths(DuesRules.LESSON_MONTHS_BACK).toString());

        jdbc.update("update course set start_date = ?::date, end_date = ?::date where id = ?::uuid", today.minusDays(4).toString(), today.minusDays(3).toString(), course);
        open = ok(call(org.owner(), "GET", statusUrl(org) + "?overdueOnly=true", null), 200);
        assertThat(JsonPath.<List<Integer>>read(open, "$.items[*].unpaidLessons")).containsExactly(2, 2);
    }

    @Test
    void aTermWithAnEndCoversEveryoneWhoWasThereDuringIt() throws Exception {
        Org org = org();
        String term = paid(org, "PER_TERM", "500");
        String ada = student(org.owner(), org, "Ada", "Kaya"); // joined in the middle of the first month
        String can = student(org.owner(), org, "Can", "Tas"); // joined after the term
        enrol(ada, term, "2026-03-10", null);
        enrol(can, term, "2026-06-05", null);
        String query = "?period=2026-03-01&periodEnd=2026-05-31";

        String before = ok(call(org.owner(), "GET", url(org, term) + "/students" + query, null), 200);
        assertThat(list(before, "$.students[*].firstName")).containsExactly("Ada");
        assertThat(read(before, "$.students[0].periods[0].end")).isEqualTo("2026-05-31");
        assertThat(list(ok(call(org.owner(), "GET", url(org, term) + query, null), 200), "$.notRecorded[*].firstName")).containsExactly("Ada");

        Map<String, Object> body = rec(ada, "2026-03-01", null);
        body.put("periodEnd", "2026-05-31");
        String saved = record(org.owner(), org, term, body);
        assertThat(read(saved, "$.periodStart")).isEqualTo("2026-03-01");
        assertThat(read(saved, "$.periodEnd")).isEqualTo("2026-05-31");
        // The term ends after the enrolment began, so it is paid although it starts before it.
        String status = ok(call(org.owner(), "GET", statusUrl(org), null), 200);
        assertThat(JsonPath.<List<Boolean>>read(status, "$.items[?(@.firstName == 'Ada')].overdue")).containsExactly(false);
        assertThat(list(status, "$.items[?(@.firstName == 'Ada')].paidUntil")).containsExactly("2026-05-31");

        // A term that shares a day with a recorded one is the same term; the next one is free.
        Map<String, Object> clash = rec(ada, "2026-05-01", null);
        clash.put("periodEnd", "2026-08-31");
        assertThat(code(call(org.owner(), "POST", url(org, term), clash), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        assertThat(code(call(org.owner(), "POST", url(org, term), rec(ada, "2026-04-15", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        Map<String, Object> next = new LinkedHashMap<>();
        next.put("studentId", ada);
        next.put("periods", List.of("2026-09-01", "2026-06-01"));
        next.put("periodEnds", List.of("2026-12-31", "2026-08-31"));
        next.put("paidOn", "2026-11-02");
        String multi = ok(call(org.owner(), "POST", url(org, term) + "/multi-period", next), 201);
        assertThat(list(multi, "$[*].periodEnd")).containsExactly("2026-08-31", "2026-12-31");
        next.put("periods", List.of("2027-01-01", "2027-02-01"));
        next.put("periodEnds", List.of("2027-03-31", "2027-04-30"));
        assertThat(code(call(org.owner(), "POST", url(org, term) + "/multi-period", next), 400)).isEqualTo("DUES_DUPLICATE_PERIOD");
        next.put("periodEnds", List.of("2027-03-31"));
        assertThat(code(call(org.owner(), "POST", url(org, term) + "/multi-period", next), 400)).isEqualTo("VALIDATION_FAILED");

        Map<String, Object> wrong = rec(can, "2026-09-01", null);
        wrong.put("periodEnd", "2026-08-31");
        assertThat(code(call(org.owner(), "POST", url(org, term), wrong), 400)).isEqualTo("DUES_PERIOD_INVALID");
        wrong.put("periodEnd", "2028-09-01");
        assertThat(code(call(org.owner(), "POST", url(org, term), wrong), 400)).isEqualTo("DUES_PERIOD_INVALID");
        assertThat(ok(call(org.owner(), "GET", url(org, term) + "/students?period=2026-12-01&periodEnd=2027-01-31", null), 200)).contains("Can");
    }

    @Test
    void aTermReadsAsItsMonths() {
        assertThat(DuesRules.periodText(termOf("2026-03-01", "2026-05-31", null))).isEqualTo("Mart 2026 - Mayıs 2026");
        assertThat(DuesRules.periodText(termOf("2026-03-01", "2026-03-31", null))).isEqualTo("Mart 2026");
        assertThat(DuesRules.periodText(termOf("2026-03-10", "2026-05-31", "Bahar"))).isEqualTo("Bahar (10.03.2026 - 31.05.2026)");
        assertThat(DuesRules.periodText(termOf("2026-03-10", null, "Bahar"))).isEqualTo("Bahar (10.03.2026)");
    }

    private static DuesPaymentEntity termOf(String start, String end, String label) {
        DuesPaymentEntity d = new DuesPaymentEntity();
        d.setBillingPeriod(BillingPeriod.PER_TERM);
        d.setPeriodStart(LocalDate.parse(start));
        d.setPeriodEnd(end == null ? null : LocalDate.parse(end));
        d.setPeriodLabel(label);
        return d;
    }

    @Test
    void thePaymentDatesOfAOneTimeCourseDecideWhoIsExpectedAndWhoIsLate() throws Exception {
        Org org = org();
        Org other = org();
        String once = paid(org, "ONE_TIME", "300");
        String window = url(org, once) + "/payment-window";
        String ada = student(org.owner(), org, "Ada", "Kaya");
        String can = student(org.owner(), org, "Can", "Tas");
        enrol(ada, once, "2026-01-01", null);
        enrol(can, once, "2026-01-01", null);
        int version = jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, once);

        assertThat(JsonPath.<Boolean>read(ok(call(org.owner(), "GET", window, null), 200), "$.enabled")).isFalse();
        Map<String, Object> r = row(ok(call(org.owner(), "GET", statusUrl(org), null), 200), ada);
        assertThat(r.get("overdue")).isEqualTo(true); // no dates: unpaid, never late
        assertThat(r.get("late")).isEqualTo(false);
        assertThat(r.get("dueOn")).isNull();

        // Still ahead: nobody is expected to have paid.
        ok(call(org.owner(), "PUT", window, dates(today().plusDays(1), today().plusDays(9))), 200);
        assertThat(row(ok(call(org.owner(), "GET", statusUrl(org), null), 200), ada).get("overdue")).isEqualTo(false);
        // Open, the last day included: unpaid, not late.
        ok(call(org.staff(), "PUT", window, dates(today().minusDays(3), today())), 200);
        r = row(ok(call(org.owner(), "GET", statusUrl(org), null), 200), ada);
        assertThat(r.get("overdue")).isEqualTo(true);
        assertThat(r.get("late")).isEqualTo(false);
        assertThat(r.get("dueOn")).isEqualTo(today().toString());
        // Over: late, and a payment after the last day is marked, one on the last day is not.
        LocalDate end = today().minusDays(2);
        ok(call(org.owner(), "PUT", window, dates(end.minusDays(5), end)), 200);
        assertThat(row(ok(call(org.owner(), "GET", statusUrl(org), null), 200), ada).get("late")).isEqualTo(true);
        Map<String, Object> onTime = rec(ada, null, null);
        onTime.put("paidOn", end.toString());
        Map<String, Object> tooLate = rec(can, null, null);
        tooLate.put("paidOn", end.plusDays(1).toString());
        assertThat(JsonPath.<Boolean>read(record(org.owner(), org, once, onTime), "$.paidLate")).isFalse();
        assertThat(JsonPath.<Boolean>read(record(org.owner(), org, once, tooLate), "$.paidLate")).isTrue();
        assertThat(row(ok(call(org.owner(), "GET", statusUrl(org), null), 200), can).get("late")).isEqualTo(false); // paid: not late any more
        assertThat(JsonPath.<String>read(ok(call(org.owner(), "GET", url(org, once) + "/students", null), 200), "$.paymentWindow.endDate")).isEqualTo(end.toString());

        assertThat(code(call(org.owner(), "PUT", window, dates(today(), today().minusDays(1))), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "PUT", window, dates(today(), today().plusYears(3))), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "PUT", window, dates(null, today())), 400)).isEqualTo("VALIDATION_FAILED");
        String monthly = paid(org, "MONTHLY", "100");
        assertThat(code(call(org.owner(), "PUT", url(org, monthly) + "/payment-window", dates(today(), today())), 400)).isEqualTo("DUES_WINDOW_ONE_TIME_ONLY");
        assertThat(code(call(other.owner(), "GET", window, null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(other.owner(), "PUT", window, dates(today(), today())), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(other.owner(), "GET", "/api/v1/providers/" + other.providerId() + "/courses/" + once + "/dues/payment-window", null), 404))
                .isEqualTo("COURSE_NOT_FOUND");
        assertThat(jdbc.queryForObject("select version from course where id = ?::uuid", Integer.class, once)).isEqualTo(version);

        ok(call(org.owner(), "DELETE", window, null), 204);
        ok(call(org.owner(), "DELETE", window, null), 204);
        String records = ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/dues/records", null), 200);
        assertThat(JsonPath.<List<Boolean>>read(records, "$.items[*].paidLate")).containsExactly(null, null); // no day to compare with
        assertThat(JsonPath.<Boolean>read(ok(call(org.owner(), "GET", window, null), 200), "$.enabled")).isFalse();
        assertThat(actions(org.providerId()).stream().filter("DUES_WINDOW_CLEARED"::equals).count()).isEqualTo(1);

        // A change of the billing period drops the dates.
        ok(call(org.owner(), "PUT", window, dates(today(), today())), 200);
        String current = ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/courses/" + once, null), 200);
        Map<String, Object> body = courseBody("SPORTS", read(current, "$.name"));
        body.putAll(Map.of("ageMin", 5, "ageMax", 80, "version", JsonPath.<Integer>read(current, "$.version"), "free", false, "priceAmount", 100,
                "billingPeriod", "MONTHLY"));
        ok(call(org.owner(), "PUT", "/api/v1/providers/" + org.providerId() + "/courses/" + once, body), 200);
        assertThat(jdbc.queryForObject("select dues_window_start from course where id = ?::uuid", java.sql.Date.class, once)).isNull();
    }

    private Map<String, Object> paidOn(String student, String period, String amount, String day) {
        Map<String, Object> m = rec(student, period, amount);
        m.put("paidOn", day);
        return m;
    }

    private static Map<String, Object> dates(LocalDate start, LocalDate end) {
        Map<String, Object> m = new java.util.HashMap<>();
        m.put("startDate", start == null ? null : start.toString());
        m.put("endDate", end == null ? null : end.toString());
        return m;
    }

    private List<String> statusNames(Org org, String course, String sort) throws Exception {
        return JsonPath.read(ok(call(org.owner(), "GET", statusUrl(org) + "?courseId=" + course + "&sort=" + sort + "&size=100", null), 200), "$.items[*].firstName");
    }
}
