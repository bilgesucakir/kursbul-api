package com.kursbul.api.attendance;

import com.kursbul.api.util.export.WorkbookAssertions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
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

/** Yoklama (attendance, doc 32): roster, create, list, correct, delete, the export, cascades and the data download. */
class AttendanceApiTest extends AttendanceTestBase {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    // ---------------------------------------------------------------- roster

    @Test
    void theRosterHoldsTheStudentsEnrolledOnThatDayWithBothEdgesIncludedSortedByTurkishName() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String zeynep = student(org.owner(), org, "Zeynep", "Demir");
        String cagla = student(org.owner(), org, "Çağla", "Kaya");
        String ece = student(org.owner(), org, "Ece", "Yılmaz");
        String starts = student(org.owner(), org, "Starts", "Later");
        String ended = student(org.owner(), org, "Ended", "Before");
        String edgeStart = student(org.owner(), org, "Edge", "Start");
        String edgeEnd = student(org.owner(), org, "Edge", "End");
        enrol(zeynep, course, "2026-01-01", null);
        enrol(cagla, course, "2026-02-01", "2026-12-01");
        enrol(ece, course, "2026-03-10", null); // starts that very day: in
        enrol(edgeStart, course, "2026-03-10", "2026-03-10"); // one day only: in
        enrol(edgeEnd, course, "2026-03-01", "2026-03-10"); // last day: in
        enrol(starts, course, "2026-03-11", null); // starts the day after: out
        enrol(ended, course, "2026-03-01", "2026-03-09"); // ended the day before: out
        String other = course(org, "SPORTS", null);
        enrol(student(org.owner(), org, "Other", "Course"), other, "2026-01-01", null); // another course: out

        String json = ok(call(org.owner(), "GET", url(org, course) + "/roster?at=2026-03-10T21:30:00Z", null), 200);
        // 21:30Z is 00:30 on 11 March in Istanbul: the Turkish day decides.
        assertThat(read(json, "$.date")).isEqualTo("2026-03-11");
        // The two Edge students are out (their enrolments ended on the 10th), the one that starts on the 11th is in.
        assertThat(JsonPath.<List<String>>read(json, "$.students[*].firstName")).containsExactly("Çağla", "Ece", "Starts", "Zeynep");

        json = ok(call(org.owner(), "GET", url(org, course) + "/roster?at=" + NOON, null), 200);
        assertThat(read(json, "$.date")).isEqualTo(DAY);
        // Turkish letters are folded: Çağla sorts before Ece (as "cagla"), not after Zeynep. Edge Start and Edge End: same first name, then last name.
        assertThat(JsonPath.<List<String>>read(json, "$.students[*].firstName")).containsExactly("Çağla", "Ece", "Edge", "Edge", "Zeynep");
        assertThat(JsonPath.<List<String>>read(json, "$.students[*].lastName")).containsExactly("Kaya", "Yılmaz", "End", "Start", "Demir");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.students[*].passive")).containsOnly(false);

        // A passive student that was enrolled that day is still on the roster, with passive true.
        jdbc.update("update student set status = 'PASSIVE' where id = ?::uuid", edgeEnd);
        json = ok(call(org.owner(), "GET", url(org, course) + "/roster?at=" + NOON, null), 200);
        assertThat(JsonPath.<List<Boolean>>read(json, "$.students[?(@.lastName=='End')].passive")).containsExactly(true);

        // Without `at` it is today.
        assertThat(read(ok(call(org.owner(), "GET", url(org, course) + "/roster", null), 200), "$.date")).isNotNull();
    }

    // ---------------------------------------------------------------- create

    @Test
    void createSavesMissingRosterStudentsAsAbsentAndKeepsTheSeconds() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        String zeynep = student(org.owner(), org, "Zeynep", "Demir");
        for (String s : List.of(ece, mert, zeynep)) {
            enrol(s, course, "2026-01-01", null);
        }
        String json = ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T12:30:15.987Z", entry(ece, true, null),
                entry(mert, false, "  hasta, annesi aradı  "))), 201);
        String id = read(json, "$.id");
        assertThat(read(json, "$.heldAt")).isEqualTo("2026-03-10T12:30:15Z"); // the fraction is cut, the seconds are kept
        assertThat(read(json, "$.heldDate")).isEqualTo("2026-03-10");
        assertThat(read(json, "$.heldTime")).isEqualTo("15:30:15");
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isEqualTo(1);
        assertThat(JsonPath.<Integer>read(json, "$.absentCount")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(json, "$.version")).isEqualTo(0);
        assertThat(read(json, "$.createdByName")).isNotBlank();
        // Zeynep was not listed: saved as absent, so the yoklama is complete. Sorted by name.
        assertThat(JsonPath.<List<String>>read(json, "$.entries[*].firstName")).containsExactly("Ece", "Mert", "Zeynep");
        assertThat(JsonPath.<List<Boolean>>read(json, "$.entries[*].present")).containsExactly(true, false, false);
        assertThat(JsonPath.<List<String>>read(json, "$.entries[*].note")).containsExactly(null, "hasta, annesi aradı", null);
        assertThat(entryCount(id)).isEqualTo(3);
        assertThat(jdbc.queryForObject("select extract(second from held_at)::int from attendance_session where id = ?::uuid", Integer.class, id))
                .isEqualTo(15);

        String got = ok(call(org.owner(), "GET", url(org, course) + "/" + id, null), 200);
        assertThat(read(got, "$.id")).isEqualTo(id);
        assertThat(JsonPath.<Integer>read(got, "$.entries.length()")).isEqualTo(3);
        assertThat(actions(org.providerId())).contains("ATTENDANCE_CREATED");
    }

    @Test
    void anEmptyOrMissingEntriesListMarksEverybodyAbsentAndABlankNoteIsNone() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String a = student(org.owner(), org, "Aa", "Bb");
        enrol(a, course, "2026-01-01", null);
        String json = ok(call(org.owner(), "POST", url(org, course), "{\"heldAt\":\"" + NOON + "\"}"), 201);
        assertThat(JsonPath.<Integer>read(json, "$.absentCount")).isEqualTo(1);
        String second = ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T14:00:00Z", entry(a, true, "   "))), 201);
        assertThat(JsonPath.<List<String>>read(second, "$.entries[*].note")).containsExactly((String) null);
        assertThat(JsonPath.<Integer>read(second, "$.presentCount")).isEqualTo(1);
        // An empty roster is a valid yoklama too.
        String empty = course(org, "SPORTS", null);
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "POST", url(org, empty), body(NOON)), 201), "$.entries.length()")).isZero();
    }

    @Test
    void aStudentWhoWasNotEnrolledThatDayOrBelongsToAnotherKurumIsRefusedAndNothingIsSaved() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String later = student(org.owner(), org, "Later", "Starter");
        enrol(later, course, "2026-03-11", null);
        String ended = student(org.owner(), org, "Ended", "Earlier");
        enrol(ended, course, "2026-01-01", "2026-03-09");
        String foreign = student(other.owner(), other, "Foreign", "Child");
        enrol(foreign, course(other, "SPORTS", null), "2026-01-01", null);
        String neverEnrolled = student(org.owner(), org, "Never", "Enrolled");
        for (String s : List.of(later, ended, foreign, neverEnrolled, UUID.randomUUID().toString())) {
            assertThat(code(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, true, null))), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        }
        assertThat(jdbc.queryForObject("select count(*) from attendance_session where course_id = ?::uuid", Integer.class, course)).isZero();
        // The same student twice is a 400, too.
        String ok = student(org.owner(), org, "Ok", "Student");
        enrol(ok, course, "2026-01-01", null);
        assertThat(code(call(org.owner(), "POST", url(org, course), body(NOON, entry(ok, true, null), entry(ok, false, null))), 400))
                .isEqualTo("ATTENDANCE_DUPLICATE_STUDENT");
    }

    @Test
    void aSecondYoklamaAtTheSameSecondIs409ButAnotherTimeOrCourseIsFine() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String other = course(org, "SPORTS", null);
        ok(call(org.owner(), "POST", url(org, course), body(NOON)), 201);
        assertThat(code(call(org.owner(), "POST", url(org, course), body("2026-03-10T12:30:15.500Z")), 409)).isEqualTo("ATTENDANCE_ALREADY_EXISTS");
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T12:30:16Z")), 201); // a second later
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T17:00:00Z")), 201); // a second lesson on the same day
        ok(call(org.owner(), "POST", url(org, other), body(NOON)), 201); // the same moment in another course
        assertThat(JsonPath.<Integer>read(ok(call(org.owner(), "GET", url(org, course), null), 200), "$.totalElements")).isEqualTo(3);
    }

    @Test
    void theTimeMustBeAfter2000AndAtMostADayAhead() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String twoDays = java.time.Instant.now().plus(java.time.Duration.ofDays(2)).toString();
        String hours = java.time.Instant.now().plus(java.time.Duration.ofHours(20)).toString();
        assertThat(code(call(org.owner(), "POST", url(org, course), body(twoDays)), 400)).isEqualTo("ATTENDANCE_TIME_INVALID");
        assertThat(code(call(org.owner(), "POST", url(org, course), body("1999-12-31T10:00:00Z")), 400)).isEqualTo("ATTENDANCE_TIME_INVALID");
        ok(call(org.owner(), "POST", url(org, course), body(hours)), 201);
        assertThat(code(call(org.owner(), "POST", url(org, course), "{\"entries\":[]}"), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", url(org, course), "{\"heldAt\":\"" + NOON + "\",\"surprise\":1}"), 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void aNoteOfMoreThan500CharactersIsRefused() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String s = student(org.owner(), org, "Long", "Note");
        enrol(s, course, "2026-01-01", null);
        assertThat(code(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, false, "x".repeat(501)))), 400)).isEqualTo("VALIDATION_FAILED");
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, false, "x".repeat(500)))), 201);
    }

    // ---------------------------------------------------------------- list, update, delete

    @Test
    void theListIsNewestFirstWithCountsAndNamesAndFiltersByTurkishDays() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String a = student(org.owner(), org, "Aa", "One");
        String b = student(org.owner(), org, "Bb", "Two");
        enrol(a, course, "2026-01-01", null);
        enrol(b, course, "2026-01-01", null);
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-09T10:00:00Z", entry(a, true, null), entry(b, true, null))), 201);
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T10:00:00Z", entry(a, true, null))), 201);
        // 21:30Z on the 10th is 00:30 on the 11th in Istanbul.
        ok(call(org.staff(), "POST", url(org, course), body("2026-03-10T21:30:00Z")), 201);

        String json = ok(call(org.owner(), "GET", url(org, course), null), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].heldDate")).containsExactly("2026-03-11", "2026-03-10", "2026-03-09");
        assertThat(JsonPath.<List<Integer>>read(json, "$.items[*].presentCount")).containsExactly(0, 1, 2);
        assertThat(JsonPath.<List<Integer>>read(json, "$.items[*].absentCount")).containsExactly(2, 1, 0);
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].createdByName")).doesNotContainNull();
        assertThat(read(json, "$.items[0].updatedByName")).isEqualTo(read(json, "$.items[0].createdByName"));

        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", url(org, course) + "?from=2026-03-10&to=2026-03-10", null), 200), "$.items[*].heldDate"))
                .containsExactly("2026-03-10");
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", url(org, course) + "?from=2026-03-10", null), 200), "$.items[*].heldDate"))
                .containsExactly("2026-03-11", "2026-03-10");
        assertThat(JsonPath.<List<String>>read(ok(call(org.owner(), "GET", url(org, course) + "?to=2026-03-09", null), 200), "$.items[*].heldDate"))
                .containsExactly("2026-03-09");
        assertThat(code(call(org.owner(), "GET", url(org, course) + "?from=2026-03-11&to=2026-03-10", null), 400)).isEqualTo("INVALID_PERIOD");
        json = ok(call(org.owner(), "GET", url(org, course) + "?size=1&page=1", null), 200);
        assertThat(JsonPath.<Integer>read(json, "$.totalPages")).isEqualTo(3);
        assertThat(read(json, "$.items[0].heldDate")).isEqualTo("2026-03-10");
    }

    @Test
    void aCorrectionNeedsTheVersionAndReplacesTimeAndEntries() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        enrol(ece, course, "2026-01-01", null);
        enrol(mert, course, "2026-01-01", null);
        String created = ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(ece, true, null), entry(mert, false, "hasta"))), 201);
        String id = read(created, "$.id");

        Map<String, Object> fix = body("2026-03-10T13:00:00Z", entry(mert, true, null));
        fix.put("version", 0);
        String json = ok(call(org.staff(), "PUT", url(org, course) + "/" + id, fix), 200);
        assertThat(JsonPath.<Integer>read(json, "$.version")).isEqualTo(1);
        assertThat(read(json, "$.heldTime")).isEqualTo("16:00:00");
        // Mert came now and lost the note; Ece was left out of the list and is saved absent (a full replace).
        assertThat(JsonPath.<List<Boolean>>read(json, "$.entries[*].present")).containsExactly(false, true);
        assertThat(JsonPath.<List<String>>read(json, "$.entries[*].note")).containsExactly(null, null);
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isEqualTo(1);
        assertThat(entryCount(id)).isEqualTo(2);

        // The old version is stale.
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, fix), 409)).isEqualTo("STALE_VERSION");
        fix.put("version", 1);
        fix.remove("heldAt");
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, fix), 400)).isEqualTo("VALIDATION_FAILED");

        // A correction of the entries alone moves the version as well.
        Map<String, Object> notes = body("2026-03-10T13:00:00Z", entry(ece, true, "geç geldi"), entry(mert, true, null));
        notes.put("version", 1);
        json = ok(call(org.owner(), "PUT", url(org, course) + "/" + id, notes), 200);
        assertThat(JsonPath.<Integer>read(json, "$.version")).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(json, "$.presentCount")).isEqualTo(2);

        // The new time may not be another yoklama's.
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-11T10:00:00Z")), 201);
        Map<String, Object> clash = body("2026-03-11T10:00:00Z", entry(ece, true, null));
        clash.put("version", 2);
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, clash), 409)).isEqualTo("ATTENDANCE_ALREADY_EXISTS");
        // Not-enrolled students are refused on a correction as well.
        String stranger = student(org.owner(), org, "Not", "Enrolled");
        Map<String, Object> bad = body("2026-03-10T13:00:00Z", entry(stranger, true, null));
        bad.put("version", 2);
        assertThat(code(call(org.owner(), "PUT", url(org, course) + "/" + id, bad), 400)).isEqualTo("STUDENT_NOT_ENROLLED");
        assertThat(actions(org.providerId())).contains("ATTENDANCE_UPDATED");
        assertThat(read(ok(call(org.owner(), "GET", url(org, course) + "/" + id, null), 200), "$.updatedByName")).isNotBlank();
    }

    @Test
    void aCorrectionKeepsAStudentWhoseEnrolmentWasEditedLaterButDropsOneLeftOutThatIsNoLongerOnTheRoster() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String mert = student(org.owner(), org, "Mert", "Kaya");
        enrol(ece, course, "2026-01-01", null);
        enrol(mert, course, "2026-01-01", null);
        String id = read(ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(ece, true, null), entry(mert, true, null))), 201), "$.id");
        // Mert's enrolment is corrected so that it starts after the day of the yoklama.
        jdbc.update("update course_enrolment set start_date = '2026-04-01' where student_id = ?::uuid", mert);
        Map<String, Object> keep = body(NOON, entry(ece, true, null), entry(mert, false, "kept"));
        keep.put("version", 0);
        String json = ok(call(org.owner(), "PUT", url(org, course) + "/" + id, keep), 200);
        assertThat(JsonPath.<List<String>>read(json, "$.entries[*].note")).containsExactly(null, "kept");
        // Left out and not on the roster any more: removed.
        Map<String, Object> drop = body(NOON, entry(ece, true, null));
        drop.put("version", 1);
        json = ok(call(org.owner(), "PUT", url(org, course) + "/" + id, drop), 200);
        assertThat(JsonPath.<Integer>read(json, "$.entries.length()")).isEqualTo(1);
        assertThat(entryCount(id)).isEqualTo(1);
    }

    @Test
    void deletingAYoklamaRemovesItsEntriesAndItIsGone() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-01-01", null);
        String id = read(ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, true, null))), 201), "$.id");
        ok(call(org.staff(), "DELETE", url(org, course) + "/" + id, null), 204);
        assertThat(code(call(org.owner(), "GET", url(org, course) + "/" + id, null), 404)).isEqualTo("ATTENDANCE_NOT_FOUND");
        assertThat(code(call(org.owner(), "DELETE", url(org, course) + "/" + id, null), 404)).isEqualTo("ATTENDANCE_NOT_FOUND");
        assertThat(entryCount(id)).isZero();
        assertThat(actions(org.providerId())).contains("ATTENDANCE_DELETED");
        // The time is free again.
        ok(call(org.owner(), "POST", url(org, course), body(NOON)), 201);
    }

    @Test
    void theLogHoldsIdsAndCountsOnlyAndAnAdminOrAForeignManagerIsRefused() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String s = student(org.owner(), org, "Secretfirst", "Secretlast");
        enrol(s, course, "2026-01-01", null);
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, false, "PrivateAbsenceNote"))), 201);
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where provider_id = ?::uuid",
                String.class, org.providerId());
        assertThat(log).doesNotContain("Secretfirst").doesNotContain("Secretlast").doesNotContain("PrivateAbsenceNote");
        assertThat(code(call(other.owner(), "GET", url(org, course), null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(admin(), "GET", url(org, course) + "/roster", null), 403)).isEqualTo("FORBIDDEN");
        // Another provider's course under my provider id is a 404.
        String foreignCourse = course(other, "SPORTS", null);
        assertThat(code(call(org.owner(), "GET", url(org, foreignCourse) + "/roster", null), 404)).isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- cascades and the data download

    @Test
    void deletingAStudentOrACourseDeletesItsAttendance() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String keep = student(org.owner(), org, "Keep", "Me");
        String gone = student(org.owner(), org, "Gone", "Soon");
        enrol(keep, course, "2026-01-01", null);
        enrol(gone, course, "2026-01-01", null);
        String id = read(ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(keep, true, null), entry(gone, true, null))), 201), "$.id");
        ok(call(org.owner(), "DELETE", "/api/v1/providers/" + org.providerId() + "/students/" + gone, null), 204);
        assertThat(entryCount(id)).isEqualTo(1);
        jdbc.update("delete from course where id = ?::uuid", course);
        assertThat(jdbc.queryForObject("select count(*) from attendance_session where id = ?::uuid", Integer.class, id)).isZero();
        assertThat(entryCount(id)).isZero();
    }

    @Test
    void deletingTheProviderDeletesItsAttendance() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-01-01", null);
        String id = read(ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, true, null))), 201), "$.id");
        jdbc.update("delete from provider where id = ?::uuid", org.providerId());
        assertThat(jdbc.queryForObject("select count(*) from attendance_session where id = ?::uuid", Integer.class, id)).isZero();
        assertThat(entryCount(id)).isZero();
    }

    @Test
    void downloadMyDataHoldsTheLinkedStudentsAttendanceWithoutTheKurumsNote() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        String app = applicationId(submit(user, childBody(course, "Linked", "Child")));
        act(org.owner(), org, app, "accept");
        String studentId = read(ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/students", null), 200), "$.items[0].id");
        jdbc.update("update course_enrolment set start_date = '2026-01-01' where student_id = ?::uuid", studentId); // enrolled before the yoklama day
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(studentId, false, "PrivateAbsenceNote"))), 201);
        String export = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/data-export", null), 200);
        assertThat(JsonPath.<Integer>read(export, "$.linkedStudents[0].attendance.length()")).isEqualTo(1);
        assertThat(read(export, "$.linkedStudents[0].attendance[0].heldAt")).isEqualTo(NOON);
        assertThat(read(export, "$.linkedStudents[0].attendance[0].courseId")).isEqualTo(course);
        assertThat(JsonPath.<Boolean>read(export, "$.linkedStudents[0].attendance[0].present")).isFalse();
        assertThat(export).doesNotContain("PrivateAbsenceNote");
    }

    // ---------------------------------------------------------------- export

    private MvcResult exportCall(Login who, Org org, String course, String query) throws Exception {
        return mvc.perform(authed(get(url(org, course) + "/export" + query), who.token())).andReturn();
    }

    private Workbook book(MockHttpServletResponse res) throws Exception {
        try (InputStream in = new ByteArrayInputStream(res.getContentAsByteArray())) {
            return WorkbookFactory.create(in);
        }
    }

    private static List<String> texts(Row row) {
        DataFormatter f = new DataFormatter();
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell c = row.getCell(i);
            out.add(c == null || c.getCellType() == org.apache.poi.ss.usermodel.CellType.BLANK ? null : f.formatCellValue(c)); // a list draws its line in empty cells too
        }
        return out;
    }

    @Test
    void theExportHasOneRowPerStudentPerYoklamaSortedByTimeThenNameWithGeldiAndGelmedi() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String evil = student(org.owner(), org, "Evil", "Name");
        // The API only takes letters in a name; a hostile value can still come from older data, so it is written directly.
        jdbc.update("update student set first_name = ? where id = ?::uuid", "=HYPERLINK(\"http://evil.example\",\"x\")", evil);
        String cagla = student(org.owner(), org, "Çağla", "Kaya");
        String zeynep = student(org.owner(), org, "Zeynep", "Demir");
        for (String s : List.of(evil, cagla, zeynep)) {
            enrol(s, course, "2026-01-01", null);
        }
        // Created out of order on purpose.
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-11T10:00:00Z", entry(zeynep, true, null), entry(cagla, true, null))), 201);
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-10T17:00:00Z", entry(zeynep, true, null))), 201);
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(cagla, false, "hasta, annesi aradı"), entry(zeynep, true, null),
                entry(evil, false, "=1+1"))), 201);
        ok(call(org.owner(), "POST", url(org, course), body("2026-03-20T10:00:00Z", entry(zeynep, true, null))), 201); // outside the range

        MvcResult res = exportCall(org.staff(), org, course, "?from=2026-03-10&to=2026-03-11&acknowledgeKvkk=true");
        MockHttpServletResponse r = res.getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo(XLSX);
        assertThat(r.getHeader("Cache-Control")).contains("no-store");
        String disposition = r.getHeader("Content-Disposition");
        assertThat(disposition).startsWith("attachment").contains(".xlsx").doesNotContain("Çağla").doesNotContain("Secret");
        assertThat(disposition).containsPattern("\"yoklama-kurs-[a-z0-9-]+-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");
        assertThat(disposition).matches("[\\x20-\\x7E]*");

        try (Workbook wb = book(r)) {
            Sheet sheet = wb.getSheet("Yoklama");
            assertThat(texts(sheet.getRow(0))).containsExactly("Tarih", "Saat", "Öğrenci", "Durum", "Not", "Ay", "Gün");
            // 10 March 15:30:15 (3 rows, by folded name: "=hyper..." < "cagla" < "zeynep"), then 20:00:00, then 11 March 13:00:00.
            assertThat(texts(sheet.getRow(1)).subList(0, 2)).containsExactly("10.03.2026", "15:30:15");
            assertThat(texts(sheet.getRow(1)).get(2)).startsWith("'=HYPERLINK"); // the apostrophe guard
            assertThat(texts(sheet.getRow(1)).get(3)).isEqualTo("Gelmedi");
            assertThat(texts(sheet.getRow(1)).get(4)).isEqualTo("'=1+1");
            // Every yoklama holds the whole roster (the students that were not listed are absent): 3 sessions x 3 students; the one on the 20th is outside.
            assertThat(sheet.getLastRowNum()).isEqualTo(9);
            assertThat(texts(sheet.getRow(2))).containsExactly("10.03.2026", "15:30:15", "Çağla Kaya", "Gelmedi", "hasta, annesi aradı", "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(3))).containsExactly("10.03.2026", "15:30:15", "Zeynep Demir", "Geldi", null, "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(4)).subList(0, 2)).containsExactly("10.03.2026", "20:00:00");
            assertThat(texts(sheet.getRow(5))).containsExactly("10.03.2026", "20:00:00", "Çağla Kaya", "Gelmedi", null, "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(6))).containsExactly("10.03.2026", "20:00:00", "Zeynep Demir", "Geldi", null, "Mart 2026", "Salı");
            assertThat(texts(sheet.getRow(7)).subList(0, 2)).containsExactly("11.03.2026", "13:00:00");
            assertThat(texts(sheet.getRow(8))).containsExactly("11.03.2026", "13:00:00", "Çağla Kaya", "Geldi", null, "Mart 2026", "Çarşamba");
            assertThat(texts(sheet.getRow(9))).containsExactly("11.03.2026", "13:00:00", "Zeynep Demir", "Geldi", null, "Mart 2026", "Çarşamba");
            WorkbookAssertions.onlyOwnFormulas(r.getContentAsByteArray());
            assertThat(wb.getSheet("Bilgi")).isNotNull();
            // The summary page: 3 lessons, 9 marks of which 4 "there"; every student has a row, and the grid a column per lesson.
            Sheet summary = wb.getSheet("Özet");
            WorkbookAssertions.plainTables(wb, "Öğrenciler", "Yoklama");
            Row numbers = summary.getRow(4); // one course and one month: no filter boxes
            assertThat(numbers.getCell(0).getNumericCellValue()).isEqualTo(3);
            assertThat(numbers.getCell(1).getNumericCellValue()).isEqualTo(4 / 9.0);
            assertThat(numbers.getCell(2).getNumericCellValue()).isEqualTo(4);
            assertThat(numbers.getCell(3).getNumericCellValue()).isEqualTo(5);
            Sheet students = wb.getSheet("Öğrenciler");
            assertThat(texts(students.getRow(0))).startsWith("Öğrenci", "Kurs", "Geldi", "Gelmedi", "Katılım oranı", "Son geldiği ders");
            assertThat(students.getLastRowNum()).isEqualTo(3);
            assertThat(texts(students.getRow(3)).subList(2, 4)).containsExactly("3", "0"); // Zeynep
            assertThat(texts(wb.getSheet("Çizelge").getRow(4))).containsExactly("Öğrenci", "10.03", "10.03", "11.03");
            assertThat(texts(wb.getSheet("Çizelge").getRow(7))).containsExactly("Zeynep Demir", "✓", "✓", "✓");
        }
        List<String> acts = actions(org.providerId());
        assertThat(acts).contains("EXPORT_ATTENDANCE");
        String log = jdbc.queryForObject("select string_agg(coalesce(details::text, ''), '|') from activity_log where action = 'EXPORT_ATTENDANCE' and provider_id = ?::uuid",
                String.class, org.providerId());
        assertThat(log).contains("\"rowCount\"").doesNotContain("Çağla").doesNotContain("hasta");
    }

    @Test
    void oneDayExportNeedsOnlyFromAndTheRangeIsChecked() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        enrol(s, course, "2026-01-01", null);
        ok(call(org.owner(), "POST", url(org, course), body(NOON, entry(s, true, null))), 201);
        MockHttpServletResponse one = exportCall(org.owner(), org, course, "?from=2026-03-10&acknowledgeKvkk=true").getResponse();
        assertThat(one.getStatus()).isEqualTo(200);
        assertThat(one.getHeader("Content-Disposition")).containsPattern("\"yoklama-kurs-[a-z0-9-]+-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");
        try (Workbook wb = book(one)) {
            assertThat(wb.getSheet("Yoklama").getLastRowNum()).isEqualTo(1);
        }
        // An empty range still gives a file with the header, and it says so.
        try (Workbook wb = book(exportCall(org.owner(), org, course, "?from=2026-05-01&to=2026-05-02&acknowledgeKvkk=true").getResponse())) {
            assertThat(wb.getSheet("Yoklama").getLastRowNum()).isEqualTo(1);
            assertThat(wb.getSheet("Yoklama").getRow(1).getCell(0).getStringCellValue()).isEqualTo("Kayıt yok.");
        }
        // 366 days is the longest range, 367 is refused.
        assertThat(exportCall(org.owner(), org, course, "?from=2025-01-01&to=2025-12-31&acknowledgeKvkk=true").getResponse().getStatus()).isEqualTo(200);
        assertThat(exportCall(org.owner(), org, course, "?from=2024-01-01&to=2024-12-31&acknowledgeKvkk=true").getResponse().getStatus()).isEqualTo(200); // leap year: 366 days
        MvcResult tooLong = exportCall(org.owner(), org, course, "?from=2024-01-01&to=2025-01-01&acknowledgeKvkk=true");
        assertThat(code(tooLong, 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, course, "?from=2026-03-11&to=2026-03-10&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, course, "?acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, course, "?from=1999-12-31&acknowledgeKvkk=true"), 400)).isEqualTo("EXPORT_RANGE_INVALID");
        assertThat(code(exportCall(org.owner(), org, course, "?from=yesterday&acknowledgeKvkk=true"), 400)).isNotBlank();
        // The KVKK flag is required.
        assertThat(code(exportCall(org.owner(), org, course, "?from=2026-03-10"), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
        assertThat(code(exportCall(org.owner(), org, course, "?from=2026-03-10&acknowledgeKvkk=false"), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
    }

    @Test
    void theExportIsForTheOwnTeamOnlyAndAForeignCourseIs404() throws Exception {
        Org org = org();
        Org other = org();
        String course = course(org, "SPORTS", null);
        String foreign = course(other, "SPORTS", null);
        String q = "?from=2026-03-10&acknowledgeKvkk=true";
        assertThat(code(exportCall(other.owner(), org, course, q), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(exportCall(admin(), org, course, q), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(exportCall(org.owner(), org, foreign, q), 404)).isEqualTo("COURSE_NOT_FOUND");
        assertThat(mvc.perform(get(url(org, course) + "/export" + q)).andReturn().getResponse().getStatus()).isEqualTo(401);
        assertThat(exportCall(org.staff(), org, course, q).getResponse().getStatus()).isEqualTo(200);
        // Refused requests are not logged as exports.
        assertThat(actions(other.providerId())).doesNotContain("EXPORT_ATTENDANCE");
    }
}
