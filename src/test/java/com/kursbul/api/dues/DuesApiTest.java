package com.kursbul.api.dues;

import com.kursbul.api.util.export.WorkbookAssertions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Aidat takibi (dues, doc 33): the pre-fill and the server side flag, the period key of every billing period, duplicates, cancel and record again,
 * bulk, multiple periods, corrections, "not recorded", free courses, the personal amount, keepDiscountedPrice, history and totals, access,
 * cascades, the data download and the Excel export.
 */
class DuesApiTest extends DuesTestBase {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    // ---------------------------------------------------------------- amount and pre-fill

    @Test
    void theAmountIsPrefilledWithTheRegularPriceNeverTheDiscountAndTheFlagIsComputedByTheServer() throws Exception {
        Org org = org();
        String course = paidWithDiscount(org, "MONTHLY", "100", "PERCENT", 20, null); // an active İndirim: 80 after the discount
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String enrolment = enrol(s, course, "2026-09-15", null);

        // No personal amount: the regular price, not the discounted one.
        String json = record(org.owner(), org, course, rec(s, "2026-10-17", null));
        assertThat(read(json, "$.billingPeriod")).isEqualTo("MONTHLY");
        assertThat(read(json, "$.periodStart")).isEqualTo("2026-10-01");
        assertThat(read(json, "$.periodEnd")).isEqualTo("2026-10-31");
        assertThat(dec(json, "$.amount")).isEqualByComparingTo("100");
        assertThat(dec(json, "$.prefillAmount")).isEqualByComparingTo("100");
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isFalse();
        assertThat(read(json, "$.status")).isEqualTo("RECORDED");
        assertThat(read(json, "$.paidOn")).isEqualTo("2026-11-02");
        assertThat(read(json, "$.courseId")).isEqualTo(course);
        assertThat(read(json, "$.studentId")).isEqualTo(s);
        assertThat(read(json, "$.version")).isEqualTo("0");

        // A personal amount set through the enrolment edit becomes the pre-fill.
        String edited = ok(call(org.owner(), "PUT", studentsUrl(org) + "/" + s + "/enrolments/" + enrolment,
                Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("80.00"))), 200);
        assertThat(dec(edited, "$.personalAmount")).isEqualByComparingTo("80");
        json = record(org.owner(), org, course, rec(s, "2026-11-05", null));
        assertThat(dec(json, "$.amount")).isEqualByComparingTo("80");
        assertThat(dec(json, "$.prefillAmount")).isEqualByComparingTo("80");
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isFalse();

        // Another amount sets the flag; the same value with another scale does not.
        json = record(org.owner(), org, course, rec(s, "2026-12-01", "1250.50"));
        assertThat(dec(json, "$.amount")).isEqualByComparingTo("1250.50");
        assertThat(dec(json, "$.prefillAmount")).isEqualByComparingTo("80");
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isTrue();
        json = record(org.owner(), org, course, rec(s, "2027-01-01", "80.0"));
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isFalse();
        // The discounted price is 80 as well, so use a student without a personal amount to see that the İndirim is not what the pre-fill follows.
        String other = student(org.owner(), org, "Mert", "Kaya");
        enrol(other, course, "2026-09-01", null);
        assertThat(dec(record(org.owner(), org, course, rec(other, "2026-10-01", null)), "$.prefillAmount")).isEqualByComparingTo("100");
    }

    @Test
    void theClientCannotSendTheFlagTheStatusOrAnUnknownField() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-09-15", null);
        for (String extra : List.of("differentAmountEntered", "status", "prefillAmount", "billingPeriod", "recordedBy")) {
            Map<String, Object> body = rec(s, "2026-10-01", null);
            body.put(extra, extra.equals("differentAmountEntered") ? false : "X");
            assertThat(code(call(org.owner(), "POST", url(org, course), body), 400)).as(extra).isEqualTo("INVALID_REQUEST");
        }
        assertThat(duesCount(course, "RECORDED")).isZero();
    }

    @Test
    void theAmountAndThePaymentDateAreChecked() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-09-15", null);
        for (String bad : List.of("0", "-5", "10.123", "1000000.01")) {
            assertThat(code(call(org.owner(), "POST", url(org, course), rec(s, "2026-10-01", bad)), 400)).as(bad).isEqualTo("VALIDATION_FAILED");
        }
        Map<String, Object> future = rec(s, "2026-10-01", null);
        future.put("paidOn", "2999-01-01");
        assertThat(code(call(org.owner(), "POST", url(org, course), future), 400)).isEqualTo("DUES_PAID_ON_INVALID");
        future.put("paidOn", "1999-12-31");
        assertThat(code(call(org.owner(), "POST", url(org, course), future), 400)).isEqualTo("DUES_PAID_ON_INVALID");
        Map<String, Object> longNote = rec(s, "2026-10-01", null);
        longNote.put("note", "x".repeat(501));
        assertThat(code(call(org.owner(), "POST", url(org, course), longNote), 400)).isEqualTo("VALIDATION_FAILED");
        // The largest allowed amount works, and the paid-on date defaults to today (Turkish day).
        Map<String, Object> max = rec(s, "2026-10-01", "1000000.00");
        max.remove("paidOn");
        String json = record(org.owner(), org, course, max);
        assertThat(read(json, "$.paidOn")).isEqualTo(java.time.LocalDate.now(java.time.ZoneId.of("Europe/Istanbul")).toString());
    }

    // ---------------------------------------------------------------- the period key of every billing period

    @Test
    void monthlyYearlyTermSessionAndOneTimeHaveTheirOwnPeriodKeys() throws Exception {
        Org org = org();

        // MONTHLY: any date of the month, and the period is required.
        String monthly = paid(org, "MONTHLY", "100");
        String m = student(org.owner(), org, "Mo", "Nthly");
        enrol(m, monthly, "2026-01-01", null);
        assertThat(code(call(org.owner(), "POST", url(org, monthly), rec(m, null, null)), 400)).isEqualTo("DUES_PERIOD_REQUIRED");
        assertThat(code(call(org.owner(), "POST", url(org, monthly), rec(m, "1999-01-01", null)), 400)).isEqualTo("DUES_PERIOD_INVALID");
        assertThat(code(call(org.owner(), "POST", url(org, monthly), rec(m, "2099-01-01", null)), 400)).isEqualTo("DUES_PERIOD_INVALID");
        assertThat(read(record(org.owner(), org, monthly, rec(m, "2026-03-31", null)), "$.periodStart")).isEqualTo("2026-03-01");
        // A label is only kept for a term course.
        Map<String, Object> labelled = rec(m, "2026-05-01", null);
        labelled.put("periodLabel", "ignored");
        assertThat(JsonPath.<Object>read(record(org.owner(), org, monthly, labelled), "$.periodLabel")).isNull();

        // YEARLY: the 12 months from the month the kurum picks; the default is the month of the first dues period, else of the enrolment start.
        String yearly = paid(org, "YEARLY", "1200");
        String y1 = student(org.owner(), org, "Yearly", "One");
        String y2 = student(org.owner(), org, "Yearly", "Two");
        enrol(y1, yearly, "2026-03-20", null);
        enrol(y2, yearly, "2026-01-01", null, "2026-06-15", null);
        String json = record(org.owner(), org, yearly, rec(y1, null, null));
        assertThat(read(json, "$.periodStart")).isEqualTo("2026-03-01");
        assertThat(read(json, "$.periodEnd")).isEqualTo("2027-02-28");
        assertThat(dec(json, "$.amount")).isEqualByComparingTo("1200");
        assertThat(read(record(org.owner(), org, yearly, rec(y2, null, null)), "$.periodStart")).isEqualTo("2026-06-01");
        assertThat(read(record(org.owner(), org, yearly, rec(y1, "2027-03-10", null)), "$.periodStart")).isEqualTo("2027-03-01"); // the next year
        // A yearly period that overlaps a recorded one is the same period, whatever month it is picked in.
        assertThat(code(call(org.owner(), "POST", url(org, yearly), rec(y1, "2026-09-01", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        assertThat(code(call(org.owner(), "POST", url(org, yearly), rec(y1, "2026-03-01", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");

        // PER_TERM: the start date the kurum picks, with an optional label.
        String term = paid(org, "PER_TERM", "3000");
        String t = student(org.owner(), org, "Term", "Student");
        enrol(t, term, "2026-09-01", null);
        Map<String, Object> body = rec(t, "2026-09-14", null);
        body.put("periodLabel", "Güz dönemi");
        json = record(org.owner(), org, term, body);
        assertThat(read(json, "$.periodStart")).isEqualTo("2026-09-14");
        assertThat(read(json, "$.periodEnd")).isEqualTo("2026-09-14");
        assertThat(read(json, "$.periodLabel")).isEqualTo("Güz dönemi");
        assertThat(code(call(org.owner(), "POST", url(org, term), body), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        assertThat(read(record(org.owner(), org, term, rec(t, "2027-02-08", null)), "$.periodStart")).isEqualTo("2027-02-08");

        // PER_SESSION: the lesson date, one record per student, course and date.
        String session = paid(org, "PER_SESSION", "250");
        String p = student(org.owner(), org, "Per", "Lesson");
        enrol(p, session, "2026-10-01", null);
        assertThat(read(record(org.owner(), org, session, rec(p, "2026-10-05", null)), "$.periodStart")).isEqualTo("2026-10-05");
        assertThat(read(record(org.owner(), org, session, rec(p, "2026-10-07", null)), "$.periodStart")).isEqualTo("2026-10-07");
        assertThat(code(call(org.owner(), "POST", url(org, session), rec(p, "2026-10-05", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");

        // ONE_TIME: no period at all, one record per student and course; a period in the request is ignored.
        String once = paid(org, "ONE_TIME", "900");
        String o = student(org.owner(), org, "Once", "Only");
        enrol(o, once, "2026-10-01", null);
        json = record(org.owner(), org, once, rec(o, null, null));
        assertThat(JsonPath.<Object>read(json, "$.periodStart")).isNull();
        assertThat(JsonPath.<Object>read(json, "$.periodEnd")).isNull();
        assertThat(read(json, "$.billingPeriod")).isEqualTo("ONE_TIME");
        assertThat(code(call(org.owner(), "POST", url(org, once), rec(o, null, null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        assertThat(code(call(org.owner(), "POST", url(org, once), rec(o, "2026-12-01", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");
    }

    @Test
    void aStudentMustBeEnrolledForThePeriodAndAForeignStudentGetsTheSameAnswer() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String late = student(org.owner(), org, "Late", "Joiner");
        String ended = student(org.owner(), org, "Gone", "Early");
        String foreign = student(other.owner(), other, "Foreign", "Student");
        enrol(late, course, "2026-11-10", null);
        enrol(ended, course, "2026-01-01", "2026-09-30");
        enrol(foreign, paid(other, "MONTHLY", "100"), "2026-01-01", null);
        // October is before the enrolment of "late" (Nov 10) and after the end of "ended" (Sep 30); November and September touch them.
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(late, "2026-10-01", null)), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(ended, "2026-10-01", null)), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(foreign, "2026-10-01", null)), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(java.util.UUID.randomUUID().toString(), "2026-10-01", null)), 400))
                .isEqualTo("STUDENT_NOT_ENROLLED");
        ok(call(org.owner(), "POST", url(org, course), rec(late, "2026-11-01", null)), 201);
        ok(call(org.owner(), "POST", url(org, course), rec(ended, "2026-09-01", null)), 201);
        assertThat(duesCount(course, "RECORDED")).isEqualTo(2);
    }

    // ---------------------------------------------------------------- duplicates, cancel, record again, billing change

    @Test
    void aDuplicatePeriodIsRefusedAndACancelledRecordStaysVisibleAndLetsThePeriodBeRecordedAgain() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-09-15", null);
        String first = read(record(org.owner(), org, course, rec(s, "2026-10-01", null)), "$.id");
        assertThat(code(call(org.owner(), "POST", url(org, course), rec(s, "2026-10-20", null)), 409)).isEqualTo("DUES_ALREADY_RECORDED");

        // The reason is required.
        String cancel = url(org, course) + "/" + first + "/cancel";
        assertThat(code(call(org.owner(), "POST", cancel, Map.of("version", 0)), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", cancel, Map.of("version", 0, "reason", "   ")), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", cancel, Map.of("version", 7, "reason", "yanlış öğrenci")), 409)).isEqualTo("STALE_VERSION");
        String cancelled = ok(call(org.staff(), "POST", cancel, Map.of("version", 0, "reason", "yanlış öğrenci")), 200);
        assertThat(read(cancelled, "$.status")).isEqualTo("CANCELLED");
        assertThat(read(cancelled, "$.cancelReason")).isEqualTo("yanlış öğrenci");
        assertThat(read(cancelled, "$.cancelledByName")).isNotEqualTo("null");
        assertThat(read(cancelled, "$.cancelledAt")).isNotEqualTo("null");

        // Still in the list, not counted as paid, and the student is "not recorded" again.
        String json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-10-01", null), 200);
        assertThat(list(json, "$.records[*].status")).containsExactly("CANCELLED");
        assertThat(read(json, "$.recordedCount")).isEqualTo("0");
        assertThat(dec(json, "$.recordedTotal")).isEqualByComparingTo("0");
        assertThat(list(json, "$.notRecorded[*].firstName")).containsExactly("Ece");

        // A cancelled record cannot be cancelled or corrected again.
        assertThat(code(call(org.owner(), "POST", cancel, Map.of("version", 1, "reason", "again")), 409)).isEqualTo("DUES_CANCELLED");
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + first,
                Map.of("version", 1, "amount", new BigDecimal("50"), "paidOn", "2026-11-02")), 409)).isEqualTo("DUES_CANCELLED");

        // The period can be recorded again (a new record).
        String second = read(record(org.owner(), org, course, rec(s, "2026-10-01", null)), "$.id");
        assertThat(second).isNotEqualTo(first);
        json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-10-01", null), 200);
        assertThat(list(json, "$.records[*].status")).containsExactlyInAnyOrder("CANCELLED", "RECORDED");
        assertThat(read(json, "$.recordedCount")).isEqualTo("1");
        assertThat(dec(json, "$.recordedTotal")).isEqualByComparingTo("100");
        assertThat(list(json, "$.notRecorded")).isEmpty();
        assertThat(duesCount(course, "CANCELLED")).isEqualTo(1);
        // Nothing was deleted, and the log has both, without the reason text.
        assertThat(actions(org.providerId())).contains("DUES_RECORDED", "DUES_CANCELLED");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid", String.class,
                org.providerId());
        assertThat(log).doesNotContain("yanlış");
    }

    @Test
    void recordsKeepTheirBillingPeriodWhenTheCourseChangesAndNewOnesUseTheCurrentOne() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-09-15", null);
        record(org.owner(), org, course, rec(s, "2026-10-01", null));
        jdbc.update("update course set billing_period = 'YEARLY', price_amount = 1200 where id = ?::uuid", course);

        // The yearly view does not show the monthly record; the student is "not recorded" for the year that starts at the first dues month (Sep 2026).
        String json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-10-17", null), 200);
        assertThat(read(json, "$.billingPeriod")).isEqualTo("YEARLY");
        assertThat(list(json, "$.records")).isEmpty();
        assertThat(list(json, "$.notRecorded[*].periodStart")).containsExactly("2026-09-01");
        assertThat(dec(json, "$.notRecorded[0].prefillAmount")).isEqualByComparingTo("1200");
        String yearly = record(org.owner(), org, course, rec(s, null, null));
        assertThat(read(yearly, "$.billingPeriod")).isEqualTo("YEARLY");
        assertThat(read(yearly, "$.periodStart")).isEqualTo("2026-09-01");

        // The history shows both, each with the billing period it was made with.
        String history = ok(call(org.owner(), "GET", studentsUrl(org) + "/" + s + "/dues", null), 200);
        assertThat(list(history, "$.items[*].billingPeriod")).containsExactlyInAnyOrder("MONTHLY", "YEARLY");
        assertThat(jdbc.queryForObject("select billing_period from dues_payment where course_id = ?::uuid and period_start = '2026-10-01'", String.class, course))
                .isEqualTo("MONTHLY");
    }

    // ---------------------------------------------------------------- "not recorded"

    @Test
    void notRecordedHonoursTheFirstPeriodTheStartAndEndDatesAndExistingRecords() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String a = student(org.owner(), org, "Aa", "Open");
        String b = student(org.owner(), org, "Bb", "FirstOctober");
        String c = student(org.owner(), org, "Cc", "EndsInOctober");
        String d = student(org.owner(), org, "Dd", "StartsInNovember");
        String e = student(org.owner(), org, "Ee", "Paid");
        String f = student(org.owner(), org, "Ff", "EndedInSeptember");
        enrol(a, course, "2026-09-15", null);
        enrol(b, course, "2026-01-01", null, "2026-10-20", null); // the first aidat period is October
        enrol(c, course, "2026-09-01", "2026-10-10");
        enrol(d, course, "2026-11-01", null);
        enrol(e, course, "2026-06-01", null);
        enrol(f, course, "2026-01-01", "2026-09-30");
        record(org.owner(), org, course, rec(e, "2026-10-01", null));
        jdbc.update("update student set status = 'PASSIVE' where id = ?::uuid", c);

        assertThat(notRecordedNames(org.owner(), org, course, "2026-10-17")).containsExactly("Aa", "Bb", "Cc");
        assertThat(notRecordedNames(org.owner(), org, course, "2026-09-01")).containsExactly("Aa", "Cc", "Ee", "Ff");
        assertThat(notRecordedNames(org.owner(), org, course, "2026-11-30")).containsExactly("Aa", "Bb", "Dd", "Ee");
        assertThat(notRecordedNames(org.owner(), org, course, "2026-08-10")).containsExactly("Ee", "Ff");

        String json = ok(call(org.staff(), "GET", url(org, course) + "?period=2026-10-17", null), 200);
        assertThat(read(json, "$.reference")).isEqualTo("2026-10-01");
        assertThat(read(json, "$.notRecorded[0].periodStart")).isEqualTo("2026-10-01");
        assertThat(read(json, "$.notRecorded[0].periodEnd")).isEqualTo("2026-10-31");
        assertThat(dec(json, "$.notRecorded[0].prefillAmount")).isEqualByComparingTo("100");
        assertThat(JsonPath.<Object>read(json, "$.notRecorded[0].personalAmount")).isNull();
        assertThat(JsonPath.<List<Boolean>>read(json, "$.notRecorded[*].passive")).containsExactly(false, false, true);
        assertThat(read(json, "$.recordedCount")).isEqualTo("1");
        assertThat(list(json, "$.records[*].firstName")).containsExactly("Ee");
        // Computed, never stored: still the single record.
        assertThat(jdbc.queryForObject("select count(*) from dues_payment where course_id = ?::uuid", Integer.class, course)).isEqualTo(1);
        // A personal amount shows as the pre-fill.
        jdbc.update("update course_enrolment set personal_amount = 75.50 where student_id = ?::uuid", a);
        json = ok(call(org.owner(), "GET", url(org, course) + "?period=2026-10-17", null), 200);
        assertThat(dec(json, "$.notRecorded[0].prefillAmount")).isEqualByComparingTo("75.50");
        assertThat(dec(json, "$.notRecorded[0].personalAmount")).isEqualByComparingTo("75.50");
    }

    @Test
    void notRecordedForYearlyTermSessionAndOneTimeCourses() throws Exception {
        Org org = org();

        // YEARLY: a new 12 month period starts at the student's own first month, every 12 months.
        String yearly = paid(org, "YEARLY", "1200");
        String y = student(org.owner(), org, "Yy", "Anchor");
        String early = student(org.owner(), org, "Zz", "FirstJune");
        enrol(y, yearly, "2026-03-20", null);
        enrol(early, yearly, "2026-01-01", null, "2026-06-15", null);
        String json = ok(call(org.owner(), "GET", url(org, yearly) + "?period=2027-02-10", null), 200);
        assertThat(list(json, "$.notRecorded[*].firstName")).containsExactly("Yy", "Zz");
        assertThat(list(json, "$.notRecorded[*].periodStart")).containsExactly("2026-03-01", "2026-06-01");
        assertThat(list(json, "$.notRecorded[*].periodEnd")).containsExactly("2027-02-28", "2027-05-31");
        assertThat(notRecordedNames(org.owner(), org, yearly, "2026-05-01")).containsExactly("Yy"); // Zz: before the first period
        json = ok(call(org.owner(), "GET", url(org, yearly) + "?period=2027-04-01", null), 200);
        assertThat(list(json, "$.notRecorded[*].periodStart")).containsExactly("2027-03-01", "2026-06-01");
        // A record of the 12 months covers every day in them; the next 12 months are open again.
        record(org.owner(), org, yearly, rec(y, null, null)); // 2026-03-01
        assertThat(notRecordedNames(org.owner(), org, yearly, "2026-12-01")).containsExactly("Zz");
        assertThat(list(ok(call(org.owner(), "GET", url(org, yearly) + "?period=2026-12-01", null), 200), "$.records[*].firstName")).containsExactly("Yy");
        assertThat(notRecordedNames(org.owner(), org, yearly, "2027-04-01")).containsExactly("Yy", "Zz");

        // PER_TERM: the date picked is the term start.
        String term = paid(org, "PER_TERM", "3000");
        String t = student(org.owner(), org, "Tt", "Early");
        String lateTerm = student(org.owner(), org, "Uu", "Late");
        enrol(t, term, "2026-09-01", null);
        enrol(lateTerm, term, "2026-09-20", null);
        assertThat(notRecordedNames(org.owner(), org, term, "2026-09-14")).containsExactly("Tt");
        record(org.owner(), org, term, rec(t, "2026-09-14", null));
        assertThat(notRecordedNames(org.owner(), org, term, "2026-09-14")).isEmpty();
        assertThat(notRecordedNames(org.owner(), org, term, "2026-09-25")).containsExactly("Tt", "Uu");

        // PER_SESSION: the students enrolled on the lesson date.
        String session = paid(org, "PER_SESSION", "250");
        String p = student(org.owner(), org, "Pp", "Lesson");
        String q = student(org.owner(), org, "Qq", "Ended");
        enrol(p, session, "2026-10-01", null);
        enrol(q, session, "2026-10-01", "2026-10-04");
        assertThat(notRecordedNames(org.owner(), org, session, "2026-10-05")).containsExactly("Pp");
        assertThat(notRecordedNames(org.owner(), org, session, "2026-10-04")).containsExactly("Pp", "Qq");
        record(org.owner(), org, session, rec(p, "2026-10-05", null));
        assertThat(notRecordedNames(org.owner(), org, session, "2026-10-05")).isEmpty();

        // ONE_TIME: the students enrolled now.
        String once = paid(org, "ONE_TIME", "900");
        String o = student(org.owner(), org, "Oo", "Open");
        String gone = student(org.owner(), org, "Gg", "Gone");
        enrol(o, once, "2026-10-01", null);
        enrol(gone, once, "2026-01-01", "2026-02-01");
        json = ok(call(org.owner(), "GET", url(org, once), null), 200);
        assertThat(list(json, "$.notRecorded[*].firstName")).containsExactly("Oo");
        assertThat(JsonPath.<Object>read(json, "$.notRecorded[0].periodStart")).isNull();
        record(org.owner(), org, once, rec(o, null, null));
        assertThat(notRecordedNames(org.owner(), org, once, null)).isEmpty();
    }

    // ---------------------------------------------------------------- bulk

    @Test
    void bulkRecordsEachStudentWithItsOwnPrefillAndSkipsTheOnesThatAreAlreadyRecorded() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String s1 = student(org.owner(), org, "Aa", "Personal");
        String s2 = student(org.owner(), org, "Bb", "Regular");
        String s3 = student(org.owner(), org, "Cc", "Done");
        String s4 = student(org.owner(), org, "Dd", "NotEnrolled");
        enrol(s1, course, "2026-01-01", null, null, "80.00");
        enrol(s2, course, "2026-01-01", null);
        enrol(s3, course, "2026-01-01", null);
        record(org.owner(), org, course, rec(s3, "2026-10-01", "95"));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("studentIds", List.of(s3, s2, s1));
        body.put("period", "2026-10-09");
        body.put("paidOn", "2026-11-02");
        body.put("note", "toplu");
        String json = ok(call(org.staff(), "POST", url(org, course) + "/bulk", body), 200);
        assertThat(list(json, "$.records[*].firstName")).containsExactly("Aa", "Bb");
        assertThat(dec(json, "$.records[0].amount")).isEqualByComparingTo("80");
        assertThat(dec(json, "$.records[1].amount")).isEqualByComparingTo("100");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.records[*].differentAmountEntered")).containsExactly(false, false);
        assertThat(list(json, "$.records[*].note")).containsOnly("toplu");
        assertThat(list(json, "$.records[*].periodStart")).containsOnly("2026-10-01");
        assertThat(list(json, "$.skipped[*].firstName")).containsExactly("Cc");
        assertThat(list(json, "$.skipped[*].reason")).containsExactly("ALREADY_RECORDED");
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);
        // Run again: everybody is skipped, nothing new.
        json = ok(call(org.owner(), "POST", url(org, course) + "/bulk", body), 200);
        assertThat(list(json, "$.records")).isEmpty();
        assertThat(list(json, "$.skipped")).hasSize(3);
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);

        // A student that is not enrolled (or of another kurum, or unknown) fails the whole request and nothing is saved.
        String foreign = student(other.owner(), other, "Foreign", "Kid");
        for (String bad : List.of(s4, foreign, java.util.UUID.randomUUID().toString())) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("studentIds", List.of(s1, bad));
            b.put("period", "2026-11-01");
            assertThat(code(call(org.owner(), "POST", url(org, course) + "/bulk", b), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        }
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);
        Map<String, Object> twice = new LinkedHashMap<>();
        twice.put("studentIds", List.of(s1, s1));
        twice.put("period", "2026-11-01");
        assertThat(code(call(org.owner(), "POST", url(org, course) + "/bulk", twice), 400)).isEqualTo("DUES_DUPLICATE_STUDENT");
        assertThat(code(call(org.owner(), "POST", url(org, course) + "/bulk", Map.of("studentIds", List.of(), "period", "2026-11-01")), 400))
                .isEqualTo("VALIDATION_FAILED");
        assertThat(actions(org.providerId()).stream().filter("DUES_RECORDED"::equals).count()).isEqualTo(3);
    }

    @Test
    void bulkForAYearlyCourseUsesEachStudentsOwnFirstMonthWhenNoPeriodIsGiven() throws Exception {
        Org org = org();
        String course = paid(org, "YEARLY", "1200");
        String a = student(org.owner(), org, "Aa", "March");
        String b = student(org.owner(), org, "Bb", "June");
        enrol(a, course, "2026-03-20", null);
        enrol(b, course, "2026-01-01", null, "2026-06-15", null);
        String json = ok(call(org.owner(), "POST", url(org, course) + "/bulk", Map.of("studentIds", List.of(a, b), "paidOn", "2026-11-02")), 200);
        assertThat(list(json, "$.records[*].periodStart")).containsExactly("2026-03-01", "2026-06-01");
    }

    // ---------------------------------------------------------------- multiple periods

    @Test
    void multiplePeriodsOfOneStudentAreEachTheirOwnRecordWithASharedDateAndNote() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-01-01", null);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("studentId", s);
        body.put("periods", List.of("2026-12-01", "2026-10-20", "2026-11-15"));
        body.put("paidOn", "2026-10-01");
        body.put("note", "peşin ödendi");
        String multi = url(org, course) + "/multi-period";
        String json = ok(call(org.owner(), "POST", multi, body), 201);
        assertThat(list(json, "$[*].periodStart")).containsExactly("2026-10-01", "2026-11-01", "2026-12-01");
        assertThat(list(json, "$[*].paidOn")).containsOnly("2026-10-01");
        assertThat(list(json, "$[*].note")).containsOnly("peşin ödendi");
        assertThat(list(json, "$[*].id").stream().distinct().count()).isEqualTo(3);
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);
        assertThat(actions(org.providerId()).stream().filter("DUES_RECORDED"::equals).count()).isEqualTo(3);

        // One period that is already recorded fails the whole request: all or nothing.
        body.put("periods", List.of("2027-01-01", "2026-12-01"));
        assertThat(code(call(org.owner(), "POST", multi, body), 409)).isEqualTo("DUES_ALREADY_RECORDED");
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);
        // The same month twice, and a period before the enrolment.
        body.put("periods", List.of("2027-01-01", "2027-01-20"));
        assertThat(code(call(org.owner(), "POST", multi, body), 400)).isEqualTo("DUES_DUPLICATE_PERIOD");
        body.put("periods", List.of("2027-01-01", "2025-12-01"));
        assertThat(code(call(org.owner(), "POST", multi, body), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        assertThat(duesCount(course, "RECORDED")).isEqualTo(3);
        // An amount is used for every period; the flag is computed for each.
        body.put("periods", List.of("2027-01-01", "2027-02-01"));
        body.put("amount", new BigDecimal("90"));
        json = ok(call(org.owner(), "POST", multi, body), 201);
        assertThat(JsonPath.<List<Boolean>>read(json, "$[*].differentAmountEntered")).containsExactly(true, true);
        // Limits, empty list, one-time course and overlapping yearly periods.
        body.remove("amount");
        body.put("periods", new ArrayList<>());
        assertThat(code(call(org.owner(), "POST", multi, body), 400)).isEqualTo("VALIDATION_FAILED");
        body.put("periods", java.util.stream.IntStream.range(0, 37).mapToObj(i -> "2026-01-01").toList());
        assertThat(code(call(org.owner(), "POST", multi, body), 400)).isEqualTo("VALIDATION_FAILED");
        String once = paid(org, "ONE_TIME", "900");
        enrol(s, once, "2026-01-01", null);
        body.put("periods", List.of("2026-10-01"));
        assertThat(code(call(org.owner(), "POST", url(org, once) + "/multi-period", body), 400)).isEqualTo("DUES_PERIOD_INVALID");
        String yearly = paid(org, "YEARLY", "1200");
        enrol(s, yearly, "2026-01-01", null);
        body.put("periods", List.of("2026-03-01", "2026-09-01"));
        assertThat(code(call(org.owner(), "POST", url(org, yearly) + "/multi-period", body), 400)).isEqualTo("DUES_DUPLICATE_PERIOD");
        body.put("periods", List.of("2026-03-01", "2027-03-01"));
        assertThat(list(ok(call(org.owner(), "POST", url(org, yearly) + "/multi-period", body), 201), "$[*].periodStart"))
                .containsExactly("2026-03-01", "2027-03-01");
    }

    // ---------------------------------------------------------------- corrections

    @Test
    void aCorrectionNeedsTheVersionRecomputesTheFlagAndLogsTheMoneyButNotTheNote() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Secretfirst", "Secretlast");
        enrol(s, course, "2026-09-15", null);
        Map<String, Object> first = rec(s, "2026-10-01", null);
        first.put("note", "PrivateFirstNote");
        String id = read(record(org.owner(), org, course, first), "$.id");

        Map<String, Object> fix = new LinkedHashMap<>();
        fix.put("version", 0);
        fix.put("amount", new BigDecimal("90"));
        fix.put("paidOn", "2026-11-03");
        fix.put("note", "PrivateSecondNote");
        String json = ok(call(org.staff(), "PUT", url(org, course) + "/" + id, fix), 200);
        assertThat(dec(json, "$.amount")).isEqualByComparingTo("90");
        assertThat(dec(json, "$.prefillAmount")).isEqualByComparingTo("100"); // what the form was filled with then
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isTrue();
        assertThat(read(json, "$.paidOn")).isEqualTo("2026-11-03");
        assertThat(read(json, "$.note")).isEqualTo("PrivateSecondNote");
        assertThat(read(json, "$.version")).isEqualTo("1");
        assertThat(read(json, "$.periodStart")).isEqualTo("2026-10-01");
        assertThat(read(json, "$.updatedByName")).isNotEqualTo("null");

        // A stale version is a conflict and changes nothing.
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, fix), 409)).isEqualTo("STALE_VERSION");
        assertThat(dec(ok(call(org.owner(), "GET", url(org, course) + "/" + id, null), 200), "$.amount")).isEqualByComparingTo("90");

        // Back to the pre-fill: the flag goes, a missing note clears the note.
        Map<String, Object> back = new LinkedHashMap<>();
        back.put("version", 1);
        back.put("amount", new BigDecimal("100.00"));
        back.put("paidOn", "2026-11-03");
        json = ok(call(org.owner(), "PUT", url(org, course) + "/" + id, back), 200);
        assertThat(JsonPath.<Boolean>read(json, "$.differentAmountEntered")).isFalse();
        assertThat(JsonPath.<Object>read(json, "$.note")).isNull();

        // Invalid corrections.
        for (Object bad : List.of(new BigDecimal("0"), new BigDecimal("12.345"), new BigDecimal("-1"))) {
            Map<String, Object> b = new LinkedHashMap<>(back);
            b.put("version", 2);
            b.put("amount", bad);
            assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, b), 400)).isEqualTo("VALIDATION_FAILED");
        }
        Map<String, Object> noAmount = new LinkedHashMap<>(back);
        noAmount.put("version", 2);
        noAmount.remove("amount");
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, noAmount), 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> future = new LinkedHashMap<>(back);
        future.put("version", 2);
        future.put("paidOn", "2999-01-01");
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, future), 400)).isEqualTo("DUES_PAID_ON_INVALID");

        // Every change is in the log, with the money values and field names, never the names or the note texts.
        assertThat(actions(org.providerId()).stream().filter("DUES_CORRECTED"::equals).count()).isEqualTo(2);
        String corrected = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid and action = 'DUES_CORRECTED'",
                String.class, org.providerId());
        assertThat(corrected).contains("amountFrom", "amountTo", "paidOnFrom", "\"note\"");
        String all = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid", String.class,
                org.providerId());
        assertThat(all).doesNotContain("Secret").doesNotContain("PrivateFirstNote").doesNotContain("PrivateSecondNote");
    }

    // ---------------------------------------------------------------- free courses

    @Test
    void aFreeCourseHasNoAidat() throws Exception {
        Org org = org();
        String free = course(org, "SPORTS", b -> { b.put("ageMin", 5); b.put("ageMax", 80); });
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String enrolment = enrol(s, free, "2026-09-15", null);
        assertThat(code(call(org.owner(), "POST", url(org, free), rec(s, "2026-10-01", null)), 400)).isEqualTo("DUES_COURSE_FREE");
        // Listing is a read: a free course answers 200 with courseFree (its old records stay readable, DuesGapsTest), only new records are refused.
        String listed = ok(call(org.owner(), "GET", url(org, free), null), 200);
        assertThat(read(listed, "$.courseFree")).isEqualTo("true");
        assertThat(list(listed, "$.records")).isEmpty();
        assertThat(list(listed, "$.notRecorded")).isEmpty();
        assertThat(code(call(org.owner(), "POST", url(org, free) + "/bulk", Map.of("studentIds", List.of(s), "period", "2026-10-01")), 400))
                .isEqualTo("DUES_COURSE_FREE");
        assertThat(code(call(org.owner(), "POST", url(org, free) + "/multi-period", Map.of("studentId", s, "periods", List.of("2026-10-01"))), 400))
                .isEqualTo("DUES_COURSE_FREE");
        // No personal amount on a free course either, and no discount to keep.
        assertThat(code(call(org.owner(), "PUT", studentsUrl(org) + "/" + s + "/enrolments/" + enrolment,
                Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("50"))), 400)).isEqualTo("PERSONAL_AMOUNT_ON_FREE_COURSE");
        String s2 = student(org.owner(), org, "Mert", "Kaya");
        assertThat(code(call(org.owner(), "POST", studentsUrl(org) + "/" + s2 + "/enrolments", Map.of("courseId", free, "keepDiscountedPrice", true)), 409))
                .isEqualTo("NO_ACTIVE_DISCOUNT");
        assertThat(duesCount(free, "RECORDED")).isZero();
    }

    // ---------------------------------------------------------------- personal amount and keepDiscountedPrice

    @Test
    void thePersonalAmountIsSetAndRemovedThroughTheEnrolmentEditAndLoggedByFieldName() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String enrolment = enrol(s, course, "2026-09-15", null);
        String edit = studentsUrl(org) + "/" + s + "/enrolments/" + enrolment;

        for (Object bad : List.of(new BigDecimal("0"), new BigDecimal("-5"), new BigDecimal("12.345"), new BigDecimal("1000000.01"))) {
            assertThat(code(call(org.owner(), "PUT", edit, Map.of("startDate", "2026-09-15", "personalAmount", bad)), 400)).as(String.valueOf(bad))
                    .isEqualTo("VALIDATION_FAILED");
        }
        String json = ok(call(org.staff(), "PUT", edit, Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("1000000.00"))), 200);
        assertThat(dec(json, "$.personalAmount")).isEqualByComparingTo("1000000");
        json = ok(call(org.owner(), "PUT", edit, Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("80.5"))), 200);
        assertThat(dec(json, "$.personalAmount")).isEqualByComparingTo("80.50");
        // It shows on the student too.
        assertThat(dec(ok(call(org.owner(), "GET", studentsUrl(org) + "/" + s, null), 200), "$.enrolments[0].personalAmount")).isEqualByComparingTo("80.50");
        // The same value again changes nothing (no field in the log); a request without it removes it (a full replace, like the first dues period).
        ok(call(org.owner(), "PUT", edit, Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("80.50"))), 200);
        json = ok(call(org.owner(), "PUT", edit, Map.of("startDate", "2026-09-15")), 200);
        assertThat(JsonPath.<Object>read(json, "$.personalAmount")).isNull();
        assertThat(jdbc.queryForObject("select personal_amount from course_enrolment where id = ?::uuid", BigDecimal.class, enrolment)).isNull();

        List<String> fields = jdbc.queryForList("select details::text from activity_log where provider_id = ?::uuid and action = 'STUDENT_ENROLMENT_UPDATED' order by id",
                String.class, org.providerId());
        assertThat(fields).hasSize(4);
        assertThat(fields.get(0)).contains("personalAmount");
        assertThat(fields.get(2)).doesNotContain("personalAmount"); // the same value again
        assertThat(fields.get(3)).contains("personalAmount");
        assertThat(String.join("", fields)).doesNotContain("80.5");
        // A foreign manager cannot edit it.
        assertThat(code(call(other.owner(), "PUT", edit, Map.of("startDate", "2026-09-15", "personalAmount", new BigDecimal("1"))), 403)).isEqualTo("FORBIDDEN");
    }

    @Test
    void keepDiscountedPriceStoresTheDiscountedPriceOnlyWhileTheCourseHasAnActiveDiscount() throws Exception {
        Org org = org();
        String percent = paidWithDiscount(org, "MONTHLY", "100", "PERCENT", 20, null);
        String amount = paidWithDiscount(org, "MONTHLY", "100", "AMOUNT", 30, java.time.LocalDate.now().plusDays(5).toString());
        String plain = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String enrolUrl = studentsUrl(org) + "/" + s + "/enrolments";

        // Without the flag nothing is kept, even with a discount.
        String e0 = ok(call(org.owner(), "POST", enrolUrl, Map.of("courseId", percent)), 201);
        assertThat(JsonPath.<Object>read(e0, "$.personalAmount")).isNull();
        // With the flag: the discounted price (percent, then amount).
        String t = student(org.owner(), org, "Mert", "Kaya");
        String e1 = ok(call(org.owner(), "POST", studentsUrl(org) + "/" + t + "/enrolments", Map.of("courseId", percent, "keepDiscountedPrice", true)), 201);
        assertThat(dec(e1, "$.personalAmount")).isEqualByComparingTo("80");
        String e2 = ok(call(org.owner(), "POST", studentsUrl(org) + "/" + t + "/enrolments", Map.of("courseId", amount, "keepDiscountedPrice", true)), 201);
        assertThat(dec(e2, "$.personalAmount")).isEqualByComparingTo("70");
        assertThat(jdbc.queryForObject("select count(*) from activity_log where provider_id = ?::uuid and details::text like '%keptDiscountedPrice%'", Integer.class,
                org.providerId())).isEqualTo(2);

        // No active discount: refused, and nothing is saved (a plain course, and an İndirim that has ended).
        String u = student(org.owner(), org, "Ayse", "Demir");
        String enrolU = studentsUrl(org) + "/" + u + "/enrolments";
        assertThat(code(call(org.owner(), "POST", enrolU, Map.of("courseId", plain, "keepDiscountedPrice", true)), 409)).isEqualTo("NO_ACTIVE_DISCOUNT");
        jdbc.update("update course set discount_ends_at = current_date - 3 where id = ?::uuid", amount);
        assertThat(code(call(org.owner(), "POST", enrolU, Map.of("courseId", amount, "keepDiscountedPrice", true)), 409)).isEqualTo("NO_ACTIVE_DISCOUNT");
        assertThat(jdbc.queryForObject("select count(*) from course_enrolment where student_id = ?::uuid", Integer.class, u)).isZero();
        // Without the flag the same student can be enrolled.
        ok(call(org.owner(), "POST", enrolU, Map.of("courseId", amount)), 201);

        // The kept price is the pre-fill; a later change of the course price is not (for the student with a personal amount); the İndirim never is.
        jdbc.update("update course_enrolment set start_date = '2026-01-01' where course_id = ?::uuid", percent);
        jdbc.update("update course set price_amount = 200 where id = ?::uuid", percent);
        assertThat(dec(record(org.owner(), org, percent, rec(t, "2026-10-01", null)), "$.prefillAmount")).isEqualByComparingTo("80");
        assertThat(dec(record(org.owner(), org, percent, rec(s, "2026-10-01", null)), "$.prefillAmount")).isEqualByComparingTo("200");
    }

    // ---------------------------------------------------------------- history and totals

    @Test
    void aStudentsHistoryAcrossCoursesAndTheProviderTotalsExcludeCancelledRecords() throws Exception {
        Org org = org();
        Org other = org();
        String a = paid(org, "MONTHLY", "100");
        String b = paid(org, "MONTHLY", "200");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String t = student(org.owner(), org, "Mert", "Kaya");
        for (String c : List.of(a, b)) {
            enrol(s, c, "2026-01-01", null);
            enrol(t, c, "2026-01-01", null);
        }
        record(org.owner(), org, a, rec(s, "2026-09-01", null));
        String oct = read(record(org.owner(), org, a, rec(s, "2026-10-01", null)), "$.id");
        record(org.owner(), org, b, rec(s, "2026-10-01", null));
        record(org.owner(), org, a, rec(t, "2026-10-01", "50"));
        Map<String, Object> late = rec(t, "2026-09-01", null);
        late.put("paidOn", "2026-12-01");
        record(org.owner(), org, a, late);
        ok(call(org.owner(), "POST", url(org, a) + "/" + oct + "/cancel", Map.of("version", 0, "reason", "x")), 200);

        // History: newest period first, cancelled ones too, both courses.
        String json = ok(call(org.staff(), "GET", studentsUrl(org) + "/" + s + "/dues", null), 200);
        assertThat(list(json, "$.items[*].periodStart")).containsExactly("2026-10-01", "2026-10-01", "2026-09-01");
        assertThat(list(json, "$.items[*].status")).containsExactlyInAnyOrder("CANCELLED", "RECORDED", "RECORDED");
        assertThat(list(json, "$.items[*].courseId")).contains(a, b);
        assertThat(read(json, "$.totalElements")).isEqualTo("3");
        json = ok(call(org.owner(), "GET", studentsUrl(org) + "/" + s + "/dues?page=1&size=2", null), 200);
        assertThat(list(json, "$.items")).hasSize(1);
        assertThat(code(call(org.owner(), "GET", studentsUrl(org) + "/" + java.util.UUID.randomUUID() + "/dues", null), 404)).isEqualTo("STUDENT_NOT_FOUND");
        String foreign = student(other.owner(), other, "Foreign", "Kid");
        assertThat(code(call(org.owner(), "GET", studentsUrl(org) + "/" + foreign + "/dues", null), 404)).isEqualTo("STUDENT_NOT_FOUND");

        // Totals by the day paid.
        String base = "/api/v1/providers/" + org.providerId() + "/dues/totals";
        json = ok(call(org.owner(), "GET", base + "?from=2026-11-01&to=2026-11-30", null), 200);
        // Paid in November and not cancelled: s Sep (100), s Oct on course b (200), t Oct (50); the cancelled Oct record is out.
        assertThat(read(json, "$.totalCount")).isEqualTo("3");
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("350");
        assertThat(read(json, "$.currency")).isEqualTo("TRY");
        assertThat(list(json, "$.rows[*].periodStart")).containsExactly("2026-09-01", "2026-10-01");
        assertThat(JsonPath.<List<Integer>>read(json, "$.rows[*].count")).containsExactly(1, 2);
        assertThat(dec(json, "$.rows[1].total")).isEqualByComparingTo("250");
        assertThat(read(json, "$.rows[0].billingPeriod")).isEqualTo("MONTHLY");
        json = ok(call(org.staff(), "GET", base + "?from=2026-11-01&to=2026-12-31&courseId=" + a, null), 200);
        assertThat(read(json, "$.totalCount")).isEqualTo("3"); // s Sep, t Oct, t Sep (paid in December); the cancelled one is out
        assertThat(dec(json, "$.totalAmount")).isEqualByComparingTo("250");
        assertThat(code(call(org.owner(), "GET", base + "?courseId=" + paid(other, "MONTHLY", "1"), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(call(org.owner(), "GET", base + "?from=2026-12-01&to=2026-11-01", null), 400)).isEqualTo("INVALID_PERIOD");
        assertThat(code(call(org.owner(), "GET", base + "?from=2010-01-01&to=2026-11-01", null), 400)).isEqualTo("INVALID_PERIOD");
        ok(call(org.owner(), "GET", base, null), 200);
    }

    // ---------------------------------------------------------------- access

    @Test
    void ownerAndStaffMayDoEverythingOthersAreRefusedAndForeignIdsAre404() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-09-15", null);
        String id = read(record(org.staff(), org, course, rec(s, "2026-10-01", null)), "$.id"); // STAFF records

        for (Login who : List.of(other.owner(), admin())) {
            assertThat(code(call(who, "GET", url(org, course), null), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(who, "POST", url(org, course), rec(s, "2026-11-01", null)), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(who, "GET", url(org, course) + "/" + id, null), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(who, "POST", url(org, course) + "/" + id + "/cancel", Map.of("version", 0, "reason", "x")), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(who, "GET", studentsUrl(org) + "/" + s + "/dues", null), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(who, "GET", "/api/v1/providers/" + org.providerId() + "/dues/totals", null), 403)).isEqualTo("FORBIDDEN");
        }
        assertThat(code(call(null, "GET", url(org, course), null), 401)).isEqualTo("UNAUTHENTICATED");
        assertThat(duesCount(course, "RECORDED")).isEqualTo(1);

        // A foreign course under my provider id, and a record of another course of mine, are 404.
        String foreignCourse = paid(other, "MONTHLY", "100");
        assertThat(code(call(org.owner(), "GET", url(org, foreignCourse), null), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(call(org.owner(), "POST", url(org, foreignCourse), rec(s, "2026-10-01", null)), 404)).isEqualTo("COURSE_NOT_FOUND");
        String mine2 = paid(org, "MONTHLY", "100");
        assertThat(code(call(org.owner(), "GET", url(org, mine2) + "/" + id, null), 404)).isEqualTo("DUES_NOT_FOUND");
        assertThat(code(call(org.owner(), "PUT", url(org, mine2) + "/" + id, Map.of("version", 0, "amount", new BigDecimal("1"), "paidOn", "2026-11-01")), 404))
                .isEqualTo("DUES_NOT_FOUND");
        assertThat(code(call(org.owner(), "GET", url(org, course) + "/" + java.util.UUID.randomUUID(), null), 404)).isEqualTo("DUES_NOT_FOUND");
        assertThat(read(ok(call(org.staff(), "GET", url(org, course) + "/" + id, null), 200), "$.id")).isEqualTo(id);
    }

    // ---------------------------------------------------------------- cascades and the data download

    @Test
    void deletingAStudentACourseOrTheProviderDeletesTheRecordsAndTheLogCountsThem() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        String keep = student(org.owner(), org, "Keep", "Me");
        String gone = student(org.owner(), org, "Gone", "Soon");
        enrol(keep, course, "2026-01-01", null);
        enrol(gone, course, "2026-01-01", null);
        record(org.owner(), org, course, rec(keep, "2026-10-01", null));
        record(org.owner(), org, course, rec(gone, "2026-10-01", null));
        record(org.owner(), org, course, rec(gone, "2026-11-01", null));
        ok(call(org.owner(), "DELETE", studentsUrl(org) + "/" + gone, null), 204);
        assertThat(duesCount(course, "RECORDED")).isEqualTo(1);
        String log = jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'STUDENT_DELETED'", String.class,
                org.providerId());
        assertThat(log).contains("\"duesRecords\"");
        jdbc.update("delete from course where id = ?::uuid", course);
        assertThat(jdbc.queryForObject("select count(*) from dues_payment where course_id = ?::uuid", Integer.class, course)).isZero();

        Org org2 = org();
        String course2 = paid(org2, "MONTHLY", "100");
        String s = student(org2.owner(), org2, "Ece", "Yilmaz");
        enrol(s, course2, "2026-01-01", null);
        record(org2.owner(), org2, course2, rec(s, "2026-10-01", null));
        jdbc.update("delete from provider where id = ?::uuid", org2.providerId());
        assertThat(jdbc.queryForObject("select count(*) from dues_payment where course_id = ?::uuid", Integer.class, course2)).isZero();
    }

    @Test
    void downloadMyDataHoldsTheLinkedStudentsDuesWithoutTheKurumsNoteOrTheCancelReason() throws Exception {
        Org org = org();
        String course = paid(org, "MONTHLY", "100");
        Login user = plainUser();
        String app = applicationId(submit(user, childBody(course, "Linked", "Child")));
        act(org.owner(), org, app, "accept");
        String studentId = read(ok(call(org.owner(), "GET", studentsUrl(org), null), 200), "$.items[0].id");
        jdbc.update("update course_enrolment set start_date = '2026-01-01' where student_id = ?::uuid", studentId);
        Map<String, Object> first = rec(studentId, "2026-10-01", "90");
        first.put("note", "PrivateDuesNote");
        record(org.owner(), org, course, first);
        String second = read(record(org.owner(), org, course, rec(studentId, "2026-11-01", null)), "$.id");
        ok(call(org.owner(), "POST", url(org, course) + "/" + second + "/cancel", Map.of("version", 0, "reason", "PrivateCancelReason")), 200);

        String export = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/data-export", null), 200);
        assertThat(JsonPath.<Integer>read(export, "$.linkedStudents[0].dues.length()")).isEqualTo(2);
        assertThat(read(export, "$.linkedStudents[0].dues[0].periodStart")).isEqualTo("2026-10-01");
        assertThat(read(export, "$.linkedStudents[0].dues[0].billingPeriod")).isEqualTo("MONTHLY");
        assertThat(dec(export, "$.linkedStudents[0].dues[0].amount")).isEqualByComparingTo("90");
        assertThat(JsonPath.<Boolean>read(export, "$.linkedStudents[0].dues[0].differentAmountEntered")).isTrue();
        assertThat(read(export, "$.linkedStudents[0].dues[0].status")).isEqualTo("RECORDED");
        assertThat(read(export, "$.linkedStudents[0].dues[1].status")).isEqualTo("CANCELLED");
        assertThat(read(export, "$.linkedStudents[0].dues[0].courseId")).isEqualTo(course);
        assertThat(export).doesNotContain("PrivateDuesNote").doesNotContain("PrivateCancelReason");
    }

    // ---------------------------------------------------------------- the Excel export

    private Workbook book(MockHttpServletResponse res) throws Exception {
        try (InputStream in = new ByteArrayInputStream(res.getContentAsByteArray())) {
            return WorkbookFactory.create(in);
        }
    }

    private static List<String> texts(Row row) {
        DataFormatter f = new DataFormatter();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell c = row.getCell(i);
            out.add(c == null || c.getCellType() == org.apache.poi.ss.usermodel.CellType.BLANK ? null : f.formatCellValue(c)); // a list draws its line in empty cells too
        }
        return out;
    }

    private MvcResult exportCall(Login who, String url) throws Exception {
        return mvc.perform(authed(get(url), who.token())).andReturn();
    }

    @Test
    void theExportHasOneRowPerRecordPaidInTheRangeWithTheColumnsTheFlagAndTheStatus() throws Exception {
        Org org = org();
        String a = paid(org, "MONTHLY", "100");
        String b = paid(org, "MONTHLY", "200");
        String nameA = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, a);
        String nameB = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, b);
        String ali = student(org.owner(), org, "Ali", "Veli");
        String cagla = student(org.owner(), org, "Çağla", "Kaya");
        String zeynep = student(org.owner(), org, "Zeynep", "Demir");
        String evil = student(org.owner(), org, "Evil", "Name");
        // The API only takes letters in a name; a hostile value can still come from older data, so it is written directly.
        jdbc.update("update student set first_name = ? where id = ?::uuid", "=HYPERLINK(\"http://evil.example\",\"x\")", evil);
        for (String s : List.of(ali, cagla, zeynep, evil)) {
            enrol(s, a, "2026-01-01", null);
            enrol(s, b, "2026-01-01", null);
        }
        record(org.owner(), org, a, rec(zeynep, "2026-10-01", null));
        Map<String, Object> noted = rec(cagla, "2026-10-01", "90");
        noted.put("note", "=1+1");
        record(org.owner(), org, a, noted);
        Map<String, Object> evilRec = rec(evil, "2026-11-01", null);
        evilRec.put("paidOn", "2026-11-10");
        record(org.owner(), org, a, evilRec);
        Map<String, Object> outside = rec(zeynep, "2026-09-01", null);
        outside.put("paidOn", "2026-10-20"); // before the range
        record(org.owner(), org, a, outside);
        String cancelled = read(record(org.owner(), org, b, rec(ali, "2026-10-01", null)), "$.id");
        ok(call(org.owner(), "POST", url(org, b) + "/" + cancelled + "/cancel", Map.of("version", 0, "reason", "yanlış kayıt")), 200);

        String base = "/api/v1/providers/" + org.providerId();
        MvcResult res = exportCall(org.staff(), base + "/dues/export?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true");
        MockHttpServletResponse r = res.getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo(XLSX);
        assertThat(r.getHeader("Cache-Control")).contains("no-store");
        String disposition = r.getHeader("Content-Disposition");
        assertThat(disposition).startsWith("attachment").containsPattern("\"aidat-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"").doesNotContain("Çağla");
        assertThat(disposition).matches("[\\x20-\\x7E]*");

        try (Workbook wb = book(r)) {
            Sheet sheet = wb.getSheet("Aidat");
            assertThat(texts(sheet.getRow(0))).containsExactly("Dönem", "Öğrenci", "Kurs", "Tutar", "Farklı tutar", "Ödeme tarihi", "Ödeme durumu", "Not", "Durum", "İptal nedeni");
            // By payment date, then period, then name: 2 Nov: Ali (cancelled), Çağla, Zeynep; 10 Nov: the hostile name.
            assertThat(sheet.getLastRowNum()).isEqualTo(4);
            assertThat(texts(sheet.getRow(1))).containsExactly("Ekim 2026", "Ali Veli", nameB, "200.00 ₺", "Hayır", "02.11.2026", "Geç", null, "İptal edildi", "yanlış kayıt");
            assertThat(texts(sheet.getRow(2))).containsExactly("Ekim 2026", "Çağla Kaya", nameA, "90.00 ₺", "Evet", "02.11.2026", "Geç", "'=1+1", "Ödendi", null);
            assertThat(texts(sheet.getRow(3))).containsExactly("Ekim 2026", "Zeynep Demir", nameA, "100.00 ₺", "Hayır", "02.11.2026", "Geç", null, "Ödendi", null);
            assertThat(texts(sheet.getRow(4)).get(1)).startsWith("'=HYPERLINK");
            assertThat(texts(sheet.getRow(4)).get(0)).isEqualTo("Kasım 2026");
            assertThat(sheet.getRow(2).getCell(3).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(90.0);
            WorkbookAssertions.onlyOwnFormulas(r.getContentAsByteArray());
            WorkbookAssertions.plainTables(wb, "Aidat", "Öğrenci ve ay");
            // The summary page: 90 + 100 + 100, 3 records, 7 of the 8 (student, course) pairs without a record for November, 1 different amount, 1 cancelled.
            Row numbers = wb.getSheet("Özet").getRow(6);
            double[] expected = {290, 3, 290 / 3.0, 7, 1, 1};
            for (int i = 0; i < expected.length; i++) {
                assertThat(numbers.getCell(i).getNumericCellValue()).as("card " + i).isEqualTo(expected[i]);
            }
            // Who has a record for which month: by the month of the record, so October's payments of 2 November are not in it.
            Sheet grid = wb.getSheet("Öğrenci ve ay");
            assertThat(texts(grid.getRow(3))).containsExactly("Öğrenci", "Kurs", "Kasım 2026", "Toplam");
            assertThat(grid.getRow(12).getCell(0).getStringCellValue()).isEqualTo("Toplam");
            assertThat(grid.getRow(12).getCell(2).getNumericCellValue()).isEqualTo(100);
            // The info sheet: the warning and the total of the records that are not cancelled (90 + 100 + 100).
            StringBuilder all = new StringBuilder();
            wb.getSheet("Bilgi").forEach(row -> all.append(String.join("|", texts(row).stream().map(x -> x == null ? "" : x).toList())).append('\n'));
            assertThat(all.toString()).contains("KVKK").contains("Tüm kurslar").contains("290");
            assertThat(all.toString().toLowerCase(java.util.Locale.ROOT)).doesNotContain("makbuz").doesNotContain("fatura").doesNotContain("receipt");
        }

        // One course only: the file name has the course, and only its rows.
        res = exportCall(org.owner(), base + "/courses/" + b + "/dues/export?from=2026-11-02&acknowledgeKvkk=true");
        assertThat(res.getResponse().getStatus()).isEqualTo(200);
        assertThat(res.getResponse().getHeader("Content-Disposition")).containsPattern("\"aidat-kurs-[a-z0-9-]+-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");
        try (Workbook wb = book(res.getResponse())) {
            assertThat(wb.getSheet("Aidat").getLastRowNum()).isEqualTo(1);
            assertThat(texts(wb.getSheet("Aidat").getRow(1)).get(2)).isEqualTo(nameB);
        }

        // The log has dates and counts only.
        assertThat(actions(org.providerId())).contains("EXPORT_DUES");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where action = 'EXPORT_DUES' and provider_id = ?::uuid",
                String.class, org.providerId());
        assertThat(log).contains("\"rowCount\"").doesNotContain("Çağla").doesNotContain("yanlış");
    }

    @Test
    void everyFileOpensWhenThereIsNothingInIt() throws Exception {
        Org org = org();
        String base = "/api/v1/providers/" + org.providerId();
        List<String> urls = new ArrayList<>(List.of("/dues/export?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true",
                "/attendance/export?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true", "/equipment/export?acknowledgeKvkk=true",
                "/exports/stats.xlsx?from=2026-11-01&to=2026-11-30", "/exports/summary.pdf?from=2026-11-01&to=2026-11-30"));
        String course = null;
        for (int round = 0; round < 4; round++) { // without a course, with one, with a student who paid nothing, with courses of every kind
            for (String url : urls) {
                MockHttpServletResponse r = exportCall(org.owner(), base + url).getResponse();
                assertThat(r.getStatus()).as(url + " " + r.getContentAsString()).isEqualTo(200);
                if (!url.contains(".pdf")) {
                    book(r).close();
                }
            }
            if (round == 0) {
                course = paid(org, "MONTHLY", "100");
                urls.addAll(List.of("/courses/" + course + "/dues/export?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true",
                        "/courses/" + course + "/attendance/export?from=2026-11-01&to=2026-11-30&acknowledgeKvkk=true",
                        "/courses/" + course + "/exports/applicants.xlsx?acknowledgeKvkk=true"));
            } else if (round == 1) {
                enrol(student(org.owner(), org, "Ali", "Veli"), course, "2026-10-01", null);
            } else if (round == 2) {
                paid(org, "ONE_TIME", "100");
                paid(org, "PER_TERM", "100");
            }
        }
    }

    @Test
    void theExportNeedsTheKvkkFlagAValidRangeAndTheOwnTeam() throws Exception {
        Org org = org();
        Org other = org();
        String course = paid(org, "MONTHLY", "100");
        String base = "/api/v1/providers/" + org.providerId();
        assertThat(code(exportCall(org.owner(), base + "/dues/export?from=2026-11-01"), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
        assertThat(code(exportCall(org.owner(), base + "/courses/" + course + "/dues/export?from=2026-11-01"), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
        assertThat(code(exportCall(org.owner(), base + "/dues/export?acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), base + "/dues/export?from=2026-12-01&to=2026-11-01&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), base + "/dues/export?from=2026-01-01&to=2027-01-02&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), base + "/dues/export?from=1999-01-01&to=1999-01-05&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(exportCall(org.owner(), base + "/dues/export?from=2026-01-01&to=2026-12-31&acknowledgeKvkk=true").getResponse().getStatus()).isEqualTo(200); // 365 days
        // A day with nothing is an empty file with the header.
        assertThat(exportCall(org.owner(), base + "/courses/" + course + "/dues/export?from=2026-02-01&acknowledgeKvkk=true").getResponse().getStatus()).isEqualTo(200);
        assertThat(code(exportCall(other.owner(), base + "/dues/export?from=2026-11-01&acknowledgeKvkk=true"), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(exportCall(admin(), base + "/dues/export?from=2026-11-01&acknowledgeKvkk=true"), 403)).isEqualTo("FORBIDDEN");
        String foreign = paid(other, "MONTHLY", "100");
        assertThat(code(exportCall(org.owner(), base + "/courses/" + foreign + "/dues/export?from=2026-11-01&acknowledgeKvkk=true"), 404)).isEqualTo("COURSE_NOT_FOUND");
    }
}
