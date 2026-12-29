package com.kursbul.api.attendance;

import com.kursbul.api.util.export.WorkbookAssertions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Attendance additions (doc 32): the duplicate-time error names the yoklama that holds the time, one student's attendance across the courses, the
 * course list filtered by a student, the course summary and the provider-wide Excel export.
 */
class AttendanceGapsTest extends AttendanceTestBase {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private String studentUrl(Org org, String studentId) {
        return "/api/v1/providers/" + org.providerId() + "/students/" + studentId + "/attendance";
    }

    private MvcResult exportCall(Login who, Org org, String query) throws Exception {
        return mvc.perform(authed(get("/api/v1/providers/" + org.providerId() + "/attendance/export" + query), who.token())).andReturn();
    }

    private static Workbook book(MockHttpServletResponse res) throws Exception {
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

    // ---------------------------------------------------------------- the duplicate error carries the yoklama

    @Test
    void theDuplicateTimeErrorNamesTheYoklamaThatHoldsTheTimeOnCreateAndOnCorrection() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String first = read(ok(call(org.owner(), "POST", url(org, course), body(NOON)), 201), "$.id");
        String other = read(ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T17:00:00Z")), 201), "$.id");

        MvcResult dup = call(org.owner(), "POST", url(org, course), body("2026-03-10T12:30:15.500Z"));
        String json = ok(dup, 409);
        assertThat(read(json, "$.code")).isEqualTo("ATTENDANCE_ALREADY_EXISTS");
        assertThat(read(json, "$.details.existing.id")).isEqualTo(first);
        assertThat(read(json, "$.details.existing.heldAt")).isEqualTo("2026-03-10T12:30:15Z");
        assertThat(read(json, "$.details.existing.heldDate")).isEqualTo(DAY);
        assertThat(read(json, "$.details.existing.heldTime")).isEqualTo("15:30:15");
        assertThat(json).doesNotContain("createdBy").doesNotContain("note");

        // Moving another yoklama onto that time: the same answer.
        Map<String, Object> move = body(NOON);
        move.put("version", 0);
        String moved = ok(call(org.owner(), "PUT", url(org, course) + "/" + other, move), 409);
        assertThat(read(moved, "$.code")).isEqualTo("ATTENDANCE_ALREADY_EXISTS");
        assertThat(read(moved, "$.details.existing.id")).isEqualTo(first);
        // Keeping its own time is not a clash.
        Map<String, Object> same = body("2026-03-10T17:00:00Z");
        same.put("version", 0);
        ok(call(org.owner(), "PUT", url(org, course) + "/" + other, same), 200);
    }

    // ---------------------------------------------------------------- one student's attendance

    @Test
    void oneStudentsAttendanceAcrossCoursesIsPagedFilteredAndSummarised() throws Exception {
        Org org = org();
        String a = course(org, "SPORTS", null);
        String b = course(org, "SPORTS", null);
        String nameA = jdbc.queryForObject("select name from course where id = ?::uuid", String.class, a);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        for (String c : List.of(a, b)) {
            enrol(ece, c, "2026-01-01", null);
        }
        enrol(mert, a, "2026-01-01", null);
        String s1 = read(ok(call(org.owner(), "POST", url(org, a), body(NOON, entry(ece, true, null), entry(mert, true, null))), 201), "$.id");
        ok(call(org.owner(), "POST", url(org, a), body("2026-03-11T10:00:00Z", entry(ece, false, "hasta, annesi aradı"))), 201);
        ok(call(org.owner(), "POST", url(org, b), body("2026-03-12T10:00:00Z", entry(ece, true, null))), 201);
        ok(call(org.owner(), "POST", url(org, a), body("2026-03-13T10:00:00Z", entry(ece, true, null))), 201);

        String json = ok(call(org.owner(), "GET", studentUrl(org, ece), null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].heldDate")).containsExactly("2026-03-13", "2026-03-12", "2026-03-11", DAY);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].courseId")).containsExactly(a, b, a, a);
        assertThat(read(json, "$.items[3].sessionId")).isEqualTo(s1);
        assertThat(read(json, "$.items[3].courseName")).isEqualTo(nameA);
        assertThat(read(json, "$.items[3].heldTime")).isEqualTo("15:30:15");
        assertThat(read(json, "$.items[3].heldAt")).isEqualTo(NOON);
        assertThat(JsonPath.<List<Boolean>>read(json, "$.items[*].present")).containsExactly(true, true, false, true);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].note")).containsExactly(null, null, "hasta, annesi aradı", null);
        assertThat(JsonPath.<Integer>read(json, "$.summary.sessionCount")).isEqualTo(4);
        assertThat(JsonPath.<Integer>read(json, "$.summary.presentCount")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(json, "$.summary.absentCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.totalElements")).isEqualTo(4);

        // Course filter and date range (Turkish days, both included).
        json = ok(call(org.staff(), "GET", studentUrl(org, ece) + "?courseId=" + a, null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(3);
        assertThat(JsonPath.<Integer>read(json, "$.summary.sessionCount")).isEqualTo(3);
        json = ok(call(org.owner(), "GET", studentUrl(org, ece) + "?from=2026-03-11&to=2026-03-12", null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].heldDate")).containsExactly("2026-03-12", "2026-03-11");
        assertThat(JsonPath.<Integer>read(json, "$.summary.presentCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.summary.absentCount")).isEqualTo(1);

        // The summary counts everything that matches, not only the page.
        json = ok(call(org.owner(), "GET", studentUrl(org, ece) + "?page=1&size=3", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.summary.sessionCount")).isEqualTo(4);
        assertThat(JsonPath.<Integer>read(json, "$.totalPages")).isEqualTo(2);

        // Mert was on the roster of three yoklamas of course A (the ones he was not ticked in are absent); a student with no marks has an empty page and zero counts.
        json = ok(call(org.owner(), "GET", studentUrl(org, mert), null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(3);
        String nobody = student(org.owner(), org, "Zeynep", "Demir");
        json = ok(call(org.owner(), "GET", studentUrl(org, nobody), null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isZero();
        assertThat(JsonPath.<Integer>read(json, "$.summary.sessionCount")).isZero();

        assertThat(code(call(org.owner(), "GET", studentUrl(org, ece) + "?from=2026-03-12&to=2026-03-11", null), 400)).isEqualTo("INVALID_PERIOD");
        assertThat(call(org.owner(), "GET", studentUrl(org, ece) + "?size=101", null).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void theStudentRouteIsForTheOwnTeamOnlyAndForeignStudentsAndCoursesAre404() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String foreignCourse = course(other, "SPORTS", null);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String foreignStudent = student(other.owner(), other, "Foreign", "Kid");
        enrol(ece, course, "2026-01-01", null);
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(ece, true, "AttendanceSecretNote"))), 201);

        assertThat(code(call(other.owner(), "GET", studentUrl(org, ece), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", studentUrl(org, ece), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(call(null, "GET", studentUrl(org, ece), null).getResponse().getStatus()).isEqualTo(401);
        MvcResult foreign = call(org.owner(), "GET", studentUrl(org, foreignStudent), null);
        assertThat(code(foreign, 404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(foreign.getResponse().getContentAsString()).doesNotContain("Foreign");
        assertThat(code(call(org.owner(), "GET", studentUrl(org, UUID.randomUUID().toString()), null), 404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(code(call(org.owner(), "GET", studentUrl(org, ece) + "?courseId=" + foreignCourse, null), 404)).isEqualTo("COURSE_NOT_FOUND");
        // The foreign kurum's own view of the same student id does not see it either.
        assertThat(code(call(other.owner(), "GET", studentUrl(other, ece), null), 404)).isEqualTo("STUDENT_NOT_FOUND");
    }

    // ---------------------------------------------------------------- the course list by student and the summary

    @Test
    void theCourseListCanBeFilteredByStudentAndTheSummaryCountsMarks() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        enrol(ece, course, "2026-01-01", null);
        enrol(mert, course, "2026-03-11", null); // joins the day after the first lesson
        String first = read(ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(ece, true, null))), 201), "$.id");
        String second = read(ok(call(org.owner(), "POST", url(org, course), body("2026-03-11T10:00:00Z", entry(mert, true, null))), 201), "$.id");
        String empty = course(org, "SPORTS", null);
        ok(call(org.owner(), "POST", url(org, empty), body(NOON)), 201); // a yoklama with nobody on it

        // No filter: both yoklamas, studentPresent is null.
        String json = ok(call(org.owner(), "GET", url(org, course), null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].id")).containsExactly(second, first);
        assertThat(JsonPath.<List<Object>>read(json, "$.items[*].studentPresent")).containsOnlyNulls();
        // Mert is only in the second one; Ece is in both (the second saved her absent).
        json = ok(call(org.owner(), "GET", url(org, course) + "?studentId=" + mert, null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].id")).containsExactly(second);
        assertThat(JsonPath.<List<Boolean>>read(json, "$.items[*].studentPresent")).containsExactly(true);
        assertThat(JsonPath.<Integer>read(json, "$.totalElements")).isEqualTo(1);
        json = ok(call(org.staff(), "GET", url(org, course) + "?studentId=" + ece, null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].id")).containsExactly(second, first);
        assertThat(JsonPath.<List<Boolean>>read(json, "$.items[*].studentPresent")).containsExactly(false, true);
        // The filter combines with the dates.
        json = ok(call(org.owner(), "GET", url(org, course) + "?studentId=" + ece + "&to=2026-03-10", null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].id")).containsExactly(first);

        // A student of another kurum: 404, no leak.
        String foreign = student(other.owner(), other, "Foreign", "Kid");
        MvcResult r = call(org.owner(), "GET", url(org, course) + "?studentId=" + foreign, null);
        assertThat(code(r, 404)).isEqualTo("STUDENT_NOT_FOUND");

        // Summary: ece present once, absent once; mert present once; roster students of both days were marked.
        json = ok(call(org.owner(), "GET", url(org, course) + "/summary", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.sessionCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(json, "$.absentCount")).isEqualTo(1);
        json = ok(call(org.staff(), "GET", url(org, course) + "/summary?studentId=" + ece, null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.sessionCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.absentCount")).isEqualTo(1);
        json = ok(call(org.owner(), "GET", url(org, course) + "/summary?from=2026-03-11&to=2026-03-11", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.sessionCount")).isEqualTo(1);
        // A course with a yoklama of an empty roster still counts the yoklama.
        json = ok(call(org.owner(), "GET", url(org, empty) + "/summary", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.sessionCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isZero();
        assertThat(JsonPath.<Integer>read(json, "$.absentCount")).isZero();

        assertThat(code(call(org.owner(), "GET", url(org, course) + "/summary?from=2026-03-12&to=2026-03-11", null), 400)).isEqualTo("INVALID_PERIOD");
        assertThat(code(call(org.owner(), "GET", url(org, course) + "/summary?studentId=" + foreign, null), 404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(code(call(other.owner(), "GET", url(org, course) + "/summary", null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", url(org, course) + "/summary", null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(org.owner(), "GET", url(org, course(other, "SPORTS", null)) + "/summary", null), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- provider-wide export

    @Test
    void theProviderWideExportHasACourseColumnSortedByTimeThenCourseThenNameAndCanBeNarrowedToOneCourse() throws Exception {
        Org org = org();
        String a = course(org, "SPORTS", null);
        String b = course(org, "SPORTS", null);
        jdbc.update("update course set name = 'Yüzme A' where id = ?::uuid", a);
        jdbc.update("update course set name = 'Basketbol B' where id = ?::uuid", b);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String zeynep = student(org.owner(), org, "Zeynep", "Demir");
        for (String c : List.of(a, b)) {
            enrol(ece, c, "2026-01-01", null);
        }
        enrol(zeynep, a, "2026-01-01", null);
        ok(call(org.owner(), "POST", url(org, a), body(NOON, entry(ece, true, "=1+1"), entry(zeynep, false, null))), 201);
        ok(call(org.owner(), "POST", url(org, b), body(NOON, entry(ece, false, "geç kaldı"))), 201); // the same moment in another course
        ok(call(org.owner(), "POST", url(org, b), body("2026-03-11T10:00:00Z", entry(ece, true, null))), 201);
        ok(call(org.owner(), "POST", url(org, a), body("2026-03-20T10:00:00Z", entry(ece, true, null))), 201); // outside the range

        MvcResult res = exportCall(org.staff(), org, "?from=2026-03-10&to=2026-03-11&acknowledgeKvkk=true");
        MockHttpServletResponse r = res.getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo(XLSX);
        assertThat(r.getHeader("Cache-Control")).contains("no-store");
        assertThat(r.getHeader("Content-Disposition")).startsWith("attachment").containsPattern("\"yoklama-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");
        try (Workbook wb = book(r)) {
            Sheet sheet = wb.getSheet("Yoklama");
            assertThat(texts(sheet.getRow(0))).containsExactly("Tarih", "Saat", "Kurs", "Öğrenci", "Durum", "Not", "Ay", "Gün");
            // 10 March 15:30:15: course "Basketbol B" before "Yüzme A", then names; then 11 March 13:00:00.
            assertThat(sheet.getLastRowNum()).isEqualTo(4);
            assertThat(texts(sheet.getRow(1))).containsExactly("10.03.2026", "15:30:15", "Basketbol B", "Ece Yilmaz", "Gelmedi", "geç kaldı", "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(2))).containsExactly("10.03.2026", "15:30:15", "Yüzme A", "Ece Yilmaz", "Geldi", "'=1+1", "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(3))).containsExactly("10.03.2026", "15:30:15", "Yüzme A", "Zeynep Demir", "Gelmedi", null, "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(4))).containsExactly("11.03.2026", "13:00:00", "Basketbol B", "Ece Yilmaz", "Geldi", null, "Mart 2026", "Çarşamba");
            WorkbookAssertions.onlyOwnFormulas(r.getContentAsByteArray());
            assertThat(wb.getSheet("Bilgi")).isNotNull();
        }
        String log = jdbc.queryForObject("select string_agg(target_type || ':' || coalesce(details::text, ''), '|') from activity_log "
                + "where action = 'EXPORT_ATTENDANCE' and provider_id = ?::uuid", String.class, org.providerId());
        assertThat(log).startsWith("PROVIDER:").contains("\"rowCount\"").doesNotContain("Ece").doesNotContain("geç");

        // Narrowed to one course: the same file layout (with the course column), only that course, the course name in the file name.
        MockHttpServletResponse one = exportCall(org.owner(), org, "?courseId=" + a + "&from=2026-03-10&acknowledgeKvkk=true").getResponse();
        assertThat(one.getStatus()).isEqualTo(200);
        assertThat(one.getHeader("Content-Disposition")).containsPattern("\"yoklama-yuzme-a-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");
        try (Workbook wb = book(one)) {
            Sheet sheet = wb.getSheet("Yoklama");
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            assertThat(texts(sheet.getRow(1)).get(2)).isEqualTo("Yüzme A");
        }

        // The apps ask this to know whether there is anything to download; it is no export.
        String count = "/api/v1/providers/" + org.providerId() + "/attendance/count";
        assertThat(mvc.perform(authed(get(count), org.staff().token())).andReturn().getResponse().getContentAsString()).matches("\\{\"sessions\":[1-9]\\d*}");
        Org empty = org();
        assertThat(mvc.perform(authed(get(count), empty.owner().token())).andReturn().getResponse().getStatus()).isEqualTo(403);
        assertThat(mvc.perform(authed(get("/api/v1/providers/" + empty.providerId() + "/attendance/count"), empty.owner().token())).andReturn().getResponse()
                .getContentAsString()).isEqualTo("{\"sessions\":0}");
    }

    @Test
    void theProviderWideExportNeedsTheKvkkFlagAValidRangeAndTheOwnTeam() throws Exception {
        Org org = org();
        Org other = org();
        String foreignCourse = course(other, "SPORTS", null);
        String q = "?from=2026-03-10&acknowledgeKvkk=true";
        assertThat(code(exportCall(org.owner(), org, "?from=2026-03-10"), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
        assertThat(code(exportCall(org.owner(), org, "?acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, "?from=2026-03-10&to=2026-03-09&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, "?from=2026-01-01&to=2027-06-01&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, q + "&courseId=" + foreignCourse), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(code(exportCall(other.owner(), org, q), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(exportCall(admin(), org, q), 403)).isEqualTo("FORBIDDEN");
        assertThat(mvc.perform(get("/api/v1/providers/" + org.providerId() + "/attendance/export" + q)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(exportCall(org.staff(), org, q).getResponse().getStatus()).isEqualTo(200); // an empty range is a valid empty file
        // Refused requests are not logged as exports; the one good request is.
        assertThat(actions(org.providerId()).stream().filter("EXPORT_ATTENDANCE"::equals).count()).isEqualTo(1);
        assertThat(actions(other.providerId())).doesNotContain("EXPORT_ATTENDANCE");
    }

}
