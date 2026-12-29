package com.kursbul.api.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.SearchTestBase;
import com.kursbul.api.util.FieldEncryptor;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.export.WorkbookAssertions;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The provider exports (API step 9c, doc 24): the applicant list, the stats workbook and the summary PDF. Applications are
 * inserted directly (exact data, including a hostile name and encrypted support needs); providers and courses go through the API.
 * Provider A is under test; provider B only supplies a foreign course.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ExportsTest extends SearchTestBase {

    private static final String PROVIDER_NAME_PREFIX = "Şişli Gençlik Kulübü ";
    private static final String COURSE_NAME = "Çocuk Yüzme Şampiyonları";
    private static final String CHILD_FIRST = "Şule";
    private static final String CHILD_LAST = "Öğretmenoğlu";
    private static final String GUARDIAN_FIRST = "Ayşe";
    private static final String GUARDIAN_LAST = "Çağlayan";
    private static final String SUPPORT_TEXT = "Astım ilacı kullanıyor, ığüşöçİ";
    private static final String EVIL_FIRST = "=HYPERLINK(\"http://evil.example\",\"x\")";
    private static final String EVIL_GUARDIAN = "+SUM(1+1)";
    private static final String EVIL_NOTE = "@SUM(A1)";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private static final java.time.format.DateTimeFormatter DAY = java.time.format.DateTimeFormatter.ofPattern("dd-MM-uuuu");

    @Autowired
    private Clock clock;
    @Autowired
    private FieldEncryptor encryptor;

    private Login ownerA;
    private Login staffA;
    private Login ownerB;
    private Login admin;
    private Login stranger;
    private String providerA;
    private String providerB;
    private String providerAName;
    private String cSport;
    private String cEdu;
    private String cB;
    private String applicantAccount;
    private String applicantEmail;
    private LocalDate today;
    private Instant now;

    @BeforeEach
    void fixture() throws Exception {
        if (providerA != null) {
            return;
        }
        today = StatsDays.today(clock);
        now = clock.instant();
        ownerA = manager();
        staffA = manager();
        ownerB = manager();
        admin = admin();
        stranger = plainUser();
        Login applicant = plainUser();
        applicantAccount = applicant.accountId();
        applicantEmail = applicant.email();

        providerAName = PROVIDER_NAME_PREFIX + newTag();
        providerA = createProviderNamed(ownerA, "CLUB", providerAName);
        addMember(providerA, staffA.accountId(), "STAFF");
        venue(ownerA, providerA, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 1", "Hall");
        cSport = publish(ownerA, providerA, courseBody("SPORTS", COURSE_NAME));
        cEdu = publish(ownerA, providerA, courseBody("EDUCATION", "Matematik Kursu"));
        providerB = createProviderNamed(ownerB, "CLUB", "B " + newTag());
        venue(ownerB, providerB, districtId(7, 2), centreLat(districtId(7, 2)), centreLng(districtId(7, 2)), true, true, null, "Test Sokak 2", "Hall");
        cB = publish(ownerB, providerB, courseBody("SPORTS", "Foreign course"));

        // cSport: an accepted child with guardian and health data, a hostile one, an adult, a withdrawn one.
        insert(cSport, CHILD_FIRST, CHILD_LAST, 10, "FEMALE", null, "CHILD", null, "ACCEPTED", GUARDIAN_FIRST, GUARDIAN_LAST, "+905551112233",
                140, "35.5", SUPPORT_TEXT, 3);
        insert(cSport, EVIL_FIRST, "Evil", 12, "MALE", null, "CHILD", null, "SUBMITTED", EVIL_GUARDIAN, "G", "+905550001122", 150, "40.0", EVIL_NOTE, 2);
        insert(cSport, "Mehmet", "Yılmaz", 25, "MALE", null, "SELF", "+905559998877", "REJECTED", null, null, null, null, null, null, 1);
        insert(cSport, "Zeynep", "Demir", 9, "FEMALE", null, "CHILD", null, "WITHDRAWN", "Fatma", "Demir", "+905553334455", null, null, null, 1);
        insert(cEdu, "Can", "Kaya", 14, "MALE", 8, "CHILD", null, "SUBMITTED", "Ali", "Kaya", "+905556667788", null, null, "Disleksi", 1);

        jdbc.update("insert into course_daily_counter (course_id, day, impressions, page_views, contact_taps, apply_starts) values (?::uuid, ?, 100, 20, 4, 12)",
                cSport, today.minusDays(3));
    }

    // ---------------------------------------------------------------- seed helpers

    /**
     * Two hours after the submission, but never past the end of that Istanbul day (nor in the future): the export
     * shows both dates, and a run between 22:00 and 24:00 would otherwise put the accept date on the next day.
     */
    private Instant acceptedAfter(Instant submitted) {
        Instant endOfDay = submitted.atZone(StatsDays.ZONE).toLocalDate().plusDays(1).atStartOfDay(StatsDays.ZONE).toInstant().minusSeconds(1);
        Instant accepted = submitted.plusSeconds(7200);
        if (accepted.isAfter(endOfDay)) accepted = endOfDay;
        return accepted.isAfter(now) ? now : accepted;
    }

    private static OffsetDateTime odt(Instant i) {
        return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
    }

    private void insert(String course, String first, String last, int age, String gender, Integer grade, String relationship, String phone,
                        String status, String gFirst, String gLast, String gPhone, Integer height, String weight, String support, int daysAgo) {
        UUID id = UUID.randomUUID();
        Instant submitted = now.minusSeconds(daysAgo * 86_400L);
        LocalDate birth = today.minusYears(age).minusDays(40);
        boolean accepted = status.equals("ACCEPTED");
        jdbc.update("insert into application (id, course_id, course_name_snapshot, provider_name_snapshot, account_id, status, applicant_first_name, "
                        + "applicant_last_name, applicant_birth_date, applicant_gender, applicant_grade, applicant_phone, relationship, guardian_first_name, "
                        + "guardian_last_name, guardian_phone, guardian_relationship, accepted_at, submitted_at) "
                        + "values (?, ?::uuid, 'c', 'p', ?::uuid, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, course, applicantAccount, status, first, last, birth, gender, grade, phone, relationship, gFirst, gLast, gPhone,
                gFirst == null ? null : "MOTHER", accepted ? odt(acceptedAfter(submitted)) : null, odt(submitted));
        if (support != null || height != null) {
            jdbc.update("insert into application_health (application_id, height_cm, weight_kg, has_support_needs, support_needs_text) values (?, ?, ?::numeric, ?, ?)",
                    id, height, weight, support != null, support == null ? null : encryptor.encrypt(support));
        }
    }

    // ---------------------------------------------------------------- calls

    private String applicantsUrl(String provider, String course, String query) {
        return "/api/v1/providers/" + provider + "/courses/" + course + "/exports/applicants.xlsx" + (query == null ? "" : "?" + query);
    }

    private MvcResult call(Login who, String url) throws Exception {
        return mvc.perform(who == null ? getReq(url) : authed(getReq(url), who.token())).andReturn();
    }

    private MockHttpServletResponse ok(Login who, String url) throws Exception {
        MvcResult r = call(who, url);
        assertThat(r.getResponse().getStatus()).as(url + " " + r.getResponse().getContentAsString()).isEqualTo(200);
        return r.getResponse();
    }

    private Workbook book(MockHttpServletResponse res) throws Exception {
        try (InputStream in = new ByteArrayInputStream(res.getContentAsByteArray())) {
            return WorkbookFactory.create(in);
        }
    }

    private static List<String> headers(Sheet sheet) {
        return rowTexts(sheet.getRow(0));
    }

    private static List<String> rowTexts(Row row) {
        List<String> out = new ArrayList<>();
        if (row == null) {
            return out;
        }
        DataFormatter f = new DataFormatter();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell c = row.getCell(i);
            out.add(c == null || c.getCellType() == CellType.BLANK ? null : f.formatCellValue(c)); // a list draws its line in empty cells too
        }
        return out;
    }

    private static List<List<String>> allRows(Sheet sheet) {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i <= sheet.getLastRowNum(); i++) {
            rows.add(rowTexts(sheet.getRow(i)));
        }
        return rows;
    }

    private static int indexOfFirstCell(List<List<String>> rows, String text) {
        for (int i = 0; i < rows.size(); i++) {
            if (!rows.get(i).isEmpty() && text.equals(rows.get(i).get(0))) {
                return i;
            }
        }
        return -1;
    }

    private static Row rowWhere(Sheet sheet, String firstCell) {
        for (int i = 0; i <= sheet.getLastRowNum(); i++) {
            Row r = sheet.getRow(i);
            if (r != null && r.getCell(0) != null && firstCell.equals(new DataFormatter().formatCellValue(r.getCell(0)))) {
                return r;
            }
        }
        throw new AssertionError("no row starting with " + firstCell);
    }

    private static String cell(Row row, int col) {
        Cell c = row.getCell(col);
        return c == null || c.getCellType() == CellType.BLANK ? null : new DataFormatter().formatCellValue(c);
    }

    private static String allText(Workbook wb) {
        StringBuilder sb = new StringBuilder();
        for (Sheet s : wb) {
            allRows(s).forEach(r -> sb.append(r).append('\n'));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 1. applicant list

    @Test
    void applicantListHasTurkishHeadersRowsAndTheRightFileHeaders() throws Exception {
        MockHttpServletResponse res = ok(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true"));
        assertThat(res.getContentType()).isEqualTo(XLSX);
        assertThat(res.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"basvurular-cocuk-yuzme-sampiyonlari-" + DAY.format(today) + ".xlsx\"");
        assertThat(res.getHeader("Cache-Control")).contains("no-store");

        try (Workbook wb = book(res)) {
            Sheet s = wb.getSheet("Başvurular");
            assertThat(headers(s)).containsExactly("Ad Soyad", "Yaş", "Cinsiyet", "Başvuran", "Veli / vasi adı soyadı", "Veli / vasi telefonu",
                    "Başvuranın telefonu", "Durum", "Başvuru tarihi", "Kabul tarihi", "Başvuru ayı", "Kabule kadar (gün)");
            assertThat(s.getLastRowNum()).isEqualTo(4);
            Row child = rowWhere(s, CHILD_FIRST + " " + CHILD_LAST);
            assertThat(cell(child, 1)).isEqualTo("10");
            assertThat(cell(child, 2)).isEqualTo("Kadın");
            assertThat(cell(child, 3)).isEqualTo("Çocuğu");
            assertThat(cell(child, 4)).isEqualTo(GUARDIAN_FIRST + " " + GUARDIAN_LAST);
            assertThat(cell(child, 5)).isEqualTo("+905551112233");
            assertThat(cell(child, 7)).isEqualTo("Kabul edildi");
            assertThat(child.getCell(8).getCellType()).isEqualTo(CellType.NUMERIC);
            assertThat(child.getCell(8).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(today.minusDays(3));
            assertThat(child.getCell(9).getLocalDateTimeCellValue().toLocalDate()).isEqualTo(today.minusDays(3));
            // An adult has no guardian columns, but a phone number of their own.
            Row adult = rowWhere(s, "Mehmet Yılmaz");
            assertThat(cell(adult, 4)).isNull();
            assertThat(cell(adult, 5)).isNull();
            assertThat(cell(adult, 6)).isEqualTo("+905559998877");
            assertThat(cell(adult, 7)).isEqualTo("Reddedildi");
            assertThat(cell(adult, 9)).isNull();
            // The summary page counts them and names nobody.
            assertThat(num(cell(rowWhere(wb.getSheet("Özet"), "Kabul edildi"), 1))).isEqualTo(1);
            assertThat(num(cell(rowWhere(wb.getSheet("Özet"), "Kadın"), 1)) + num(cell(rowWhere(wb.getSheet("Özet"), "Erkek"), 1))).isEqualTo(4);
            assertThat(allRows(wb.getSheet("Özet")).toString()).doesNotContain(CHILD_FIRST).doesNotContain(GUARDIAN_LAST);
            // The info sheet warns about KVKK and says nothing about people.
            assertThat(allRows(wb.getSheet("Bilgi")).toString()).contains("KVKK").doesNotContain(CHILD_FIRST);
            // No account email or id anywhere in the file.
            assertThat(allText(wb)).doesNotContain(applicantEmail).doesNotContain(applicantAccount);
        }
    }

    @Test
    void educationCourseShowsGradeAndNoGenderColumn() throws Exception {
        try (Workbook wb = book(ok(ownerA, applicantsUrl(providerA, cEdu, "acknowledgeKvkk=true")))) {
            Sheet s = wb.getSheet("Başvurular");
            assertThat(headers(s)).containsExactly("Ad Soyad", "Yaş / Sınıf", "Başvuran", "Veli / vasi adı soyadı", "Veli / vasi telefonu",
                    "Başvuranın telefonu", "Durum", "Başvuru tarihi", "Kabul tarihi", "Başvuru ayı", "Kabule kadar (gün)");
            assertThat(cell(s.getRow(1), 1)).isEqualTo("8. sınıf");
        }
    }

    @Test
    void healthDataIsNeverExported() throws Exception {
        // Owner decision 2026-12-06: no health column, with or without includeHealth (the parameter is ignored, not refused).
        for (String q : new String[]{"acknowledgeKvkk=true", "acknowledgeKvkk=true&includeHealth=true"}) {
            for (String course : new String[]{cSport, cEdu}) {
                MockHttpServletResponse res = ok(ownerA, applicantsUrl(providerA, course, q));
                try (Workbook wb = book(res)) {
                    assertThat(headers(wb.getSheet("Başvurular"))).doesNotContain("Boy (cm)", "Kilo (kg)", "Destek ihtiyacı", "Destek ihtiyacı açıklaması");
                    assertThat(allText(wb)).doesNotContain("Astım").doesNotContain(SUPPORT_TEXT).doesNotContain("Disleksi").doesNotContain("140");
                    assertThat(allText(wb)).contains("Sağlık bilgileri (boy, kilo, özel destek ihtiyacı) dışa aktarılmaz.");
                }
                try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(res.getContentAsByteArray()))) {
                    ZipEntry e;
                    while ((e = zip.getNextEntry()) != null) {
                        String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                        assertThat(xml).as(e.getName()).doesNotContain("Astım").doesNotContain("Disleksi").doesNotContain("Destek ihtiyacı");
                    }
                }
            }
        }
    }
    @Test
    void theKvkkAcknowledgementIsRequired() throws Exception {
        for (String q : new String[]{null, "includeHealth=true", "acknowledgeKvkk=false"}) {
            MvcResult r = call(ownerA, applicantsUrl(providerA, cSport, q));
            assertThat(r.getResponse().getStatus()).as(String.valueOf(q)).isEqualTo(400);
            assertThat(read(r.getResponse().getContentAsString(), "$.code")).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
            assertThat(r.getResponse().getContentAsString()).doesNotContain(CHILD_FIRST);
        }
    }

    @Test
    void statusesNarrowTheList() throws Exception {
        try (Workbook wb = book(ok(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true&statuses=ACCEPTED")))) {
            assertThat(wb.getSheet("Başvurular").getLastRowNum()).isEqualTo(1);
        }
        try (Workbook wb = book(ok(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true&statuses=ACCEPTED,REJECTED")))) {
            assertThat(wb.getSheet("Başvurular").getLastRowNum()).isEqualTo(2);
        }
        assertThat(call(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true&statuses=NOPE")).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void textThatLooksLikeAFormulaIsStoredAsPlainText() throws Exception {
        MockHttpServletResponse res = ok(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true"));
        try (Workbook wb = book(res)) {
            Sheet s = wb.getSheet("Başvurular");
            Row evil = null;
            for (int i = 1; i <= s.getLastRowNum(); i++) {
                if (cell(s.getRow(i), 0).contains("HYPERLINK")) {
                    evil = s.getRow(i);
                }
            }
            assertThat(evil).isNotNull();
            assertThat(evil.getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(evil.getCell(0).getStringCellValue()).startsWith("'=HYPERLINK(");
            assertThat(evil.getCell(4).getCellType()).isEqualTo(CellType.STRING);
            assertThat(evil.getCell(4).getStringCellValue()).startsWith("'+SUM(1+1)");
            // The phone number keeps its plus sign (digits only cannot be a formula).
            assertThat(evil.getCell(5).getStringCellValue()).isEqualTo("+905550001122");
            WorkbookAssertions.onlyOwnFormulas(res.getContentAsByteArray());
        }
    }

    // ---------------------------------------------------------------- access

    @Test
    void accessToTheExportsIsLikeTheOtherProviderRoutes() throws Exception {
        String own = applicantsUrl(providerA, cSport, "acknowledgeKvkk=true");
        assertThat(call(null, own).getResponse().getStatus()).isEqualTo(401);
        assertThat(call(stranger, own).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(admin, own).getResponse().getStatus()).isEqualTo(403);
        assertThat(call(ownerB, own).getResponse().getStatus()).isEqualTo(403);
        // STAFF may export (doc 10: owner and staff).
        assertThat(call(staffA, own).getResponse().getStatus()).isEqualTo(200);
        // A course of another provider under my provider id: 404, same answer as an unknown id, no data.
        MvcResult foreign = call(ownerA, applicantsUrl(providerA, cB, "acknowledgeKvkk=true"));
        MvcResult unknown = call(ownerA, applicantsUrl(providerA, UUID.randomUUID().toString(), "acknowledgeKvkk=true"));
        assertThat(foreign.getResponse().getStatus()).isEqualTo(404);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(404);
        assertThat(read(foreign.getResponse().getContentAsString(), "$.code")).isEqualTo("COURSE_NOT_FOUND");
        assertThat(foreign.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
        for (String url : new String[]{"/api/v1/providers/" + providerA + "/exports/stats.xlsx", "/api/v1/providers/" + providerA + "/exports/summary.pdf"}) {
            assertThat(call(null, url).getResponse().getStatus()).isEqualTo(401);
            assertThat(call(stranger, url).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(admin, url).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(ownerB, url).getResponse().getStatus()).isEqualTo(403);
            assertThat(call(staffA, url).getResponse().getStatus()).isEqualTo(200);
        }
    }

    // ---------------------------------------------------------------- activity log

    private List<String> logged(String action, String provider) {
        return jdbc.queryForList("select coalesce(details::text, '') || ' ' || coalesce(target_type, '') || ' ' || coalesce(target_id::text, '') "
                + "from activity_log where action = ? and provider_id = ?::uuid order by occurred_at", String.class, action, provider);
    }

    @Test
    void everyExportIsLoggedWithoutAnyData() throws Exception {
        Login logOwner = manager();
        String p = createProviderNamed(logOwner, "CLUB", "Log " + newTag());
        venue(logOwner, p, districtId(7, 0), centreLat(districtId(7, 0)), centreLng(districtId(7, 0)), true, true, null, "Test Sokak 3", "Hall");
        String course = publish(logOwner, p, courseBody("SPORTS", "Log course " + newTag()));
        ok(logOwner, applicantsUrl(p, course, "acknowledgeKvkk=true"));
        ok(logOwner, "/api/v1/providers/" + p + "/exports/stats.xlsx?from=2026-11-01&to=2026-11-30");
        ok(logOwner, "/api/v1/providers/" + p + "/exports/summary.pdf?from=2026-11-01&to=2026-11-30");
        // A refused export (no acknowledgement, bad period) writes nothing.
        call(logOwner, applicantsUrl(p, course, null));
        call(logOwner, "/api/v1/providers/" + p + "/exports/stats.xlsx?from=2026-12-01&to=2026-11-01");

        List<String> a = logged("EXPORT_APPLICANTS", p);
        assertThat(a).hasSize(1);
        assertThat(a.get(0)).contains("\"rowCount\": 0").doesNotContain("includeHealth").contains("COURSE").contains(course);
        List<String> s = logged("EXPORT_STATS", p);
        assertThat(s).hasSize(1);
        assertThat(s.get(0)).contains("2026-11-01").contains("2026-11-30").contains("PROVIDER").contains(p);
        assertThat(logged("EXPORT_SUMMARY", p)).hasSize(1);

        // The log of the main provider never holds a name, a phone or a support text of the file.
        ok(ownerA, applicantsUrl(providerA, cSport, "acknowledgeKvkk=true&includeHealth=true"));
        String all = String.join("\n", logged("EXPORT_APPLICANTS", providerA));
        assertThat(all).contains("\"rowCount\": 4").doesNotContain("includeHealth");
        for (String secret : new String[]{CHILD_FIRST, CHILD_LAST, GUARDIAN_FIRST, "+90555", "Astım", EVIL_FIRST, applicantEmail}) {
            assertThat(all).doesNotContain(secret);
        }
        // The owner sees the entry in the history (doc 22).
        String history = ok(ownerA, "/api/v1/providers/" + providerA + "/activity?targetId=" + cSport).getContentAsString();
        assertThat((List<?>) JsonPath.read(history, "$.items[?(@.action=='EXPORT_APPLICANTS')]")).isNotEmpty();
    }

    // ---------------------------------------------------------------- stats.xlsx = the JSON stats

    private String json(String url) throws Exception {
        return ok(ownerA, url).getContentAsString();
    }

    private static long num(String v) {
        return Long.parseLong(v);
    }

    private static long jsonLong(String json, String path) {
        return ((Number) JsonPath.read(json, path)).longValue();
    }

    @Test
    void statsWorkbookHasTheNumbersOfTheJsonStatsAndHidesSmallGroups() throws Exception {
        String q = "from=" + today.minusDays(29) + "&to=" + today;
        String base = "/api/v1/providers/" + providerA;
        String ov = json(base + "/stats/overview?" + q);
        String fu = json(base + "/stats/funnel?granularity=MONTH&" + q);
        String ap = json(base + "/stats/applications?" + q);
        String who = json(base + "/stats/who-applies?" + q);

        MockHttpServletResponse res = ok(ownerA, base + "/exports/stats.xlsx?" + q);
        assertThat(res.getContentType()).isEqualTo(XLSX);
        assertThat(res.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"istatistikler-" + DAY.format(today) + ".xlsx\"");
        try (Workbook wb = book(res)) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(7);
            WorkbookAssertions.onlyOwnFormulas(res.getContentAsByteArray());

            Sheet courses = wb.getSheet("Kurslar");
            List<String> head = headers(courses);
            int applications = head.indexOf("Başvuru");
            int opened = head.indexOf("Sayfası açıldı");
            int courseCount = ((List<?>) JsonPath.read(ov, "$.courses")).size();
            assertThat(courseCount).isEqualTo(2);
            assertThat(courses.getLastRowNum()).isEqualTo(courseCount + 1);
            for (int i = 0; i < courseCount; i++) {
                Row row = rowWhere(courses, JsonPath.read(ov, "$.courses[" + i + "].name"));
                assertThat(num(cell(row, applications))).isEqualTo(jsonLong(ov, "$.courses[" + i + "].applications"));
                assertThat(num(cell(row, opened))).isEqualTo(jsonLong(ov, "$.courses[" + i + "].pageViews"));
                assertThat(num(cell(row, head.indexOf("Popülerlik sırası")))).isEqualTo(jsonLong(ov, "$.courses[" + i + "].popularityRank"));
            }
            Row total = rowWhere(courses, "Toplam");
            assertThat(num(cell(total, applications))).isEqualTo(jsonLong(ov, "$.totals.applications")).isEqualTo(5);
            assertThat(num(cell(total, opened))).isEqualTo(jsonLong(ov, "$.totals.pageViews")).isEqualTo(20);
            assertThat(num(cell(total, head.indexOf("Aramada görüldü")))).isEqualTo(jsonLong(fu, "$.total.impressions")).isEqualTo(100);
            assertThat(total.getCell(head.indexOf("Başvuru oranı")).getNumericCellValue()).isEqualTo(((Number) JsonPath.read(fu, "$.total.rates.applicationRate")).doubleValue());

            // The summary page: this period and the one before.
            Row step = rowWhere(wb.getSheet("Özet"), "Başvurdu");
            assertThat(num(cell(step, 1))).isEqualTo(jsonLong(ap, "$.total.applications")).isEqualTo(5);
            assertThat(num(cell(step, 2))).isEqualTo(jsonLong(fu, "$.previousTotal.applications"));

            // The months add up to the period.
            Sheet months = wb.getSheet("Aylar");
            assertThat(months.getLastRowNum()).isEqualTo(((List<?>) JsonPath.read(fu, "$.series")).size());
            long sum = 0;
            for (int i = 1; i <= months.getLastRowNum(); i++) {
                sum += num(cell(months.getRow(i), headers(months).indexOf("Başvuru")));
            }
            assertThat(sum).isEqualTo(5);

            // Who applies: every JSON bucket, and "<5" where the JSON says suppressed.
            List<List<String>> rows = allRows(wb.getSheet("Kimler başvuruyor"));
            int at = indexOfFirstCell(rows, "Yaş dağılımı");
            assertThat(at).isGreaterThanOrEqualTo(0);
            List<Map<String, Object>> buckets = JsonPath.read(who, "$.ageDistribution.buckets");
            assertThat(buckets).isNotEmpty();
            for (int i = 0; i < buckets.size(); i++) {
                Map<String, Object> b = buckets.get(i);
                String shown = rows.get(at + 2 + i).get(1);
                assertThat(shown).isEqualTo(Boolean.TRUE.equals(b.get("suppressed")) ? "<5" : String.valueOf(b.get("count")));
            }
            assertThat(JsonPath.<Boolean>read(who, "$.genderSplit.male.suppressed")).isTrue();
            int g = indexOfFirstCell(rows, "Cinsiyet (spor)");
            assertThat(rows.get(g + 2)).containsExactly("Erkek", "<5");
            assertThat(rows.get(g + 3)).containsExactly("Kadın", "<5");
            // No applicant name anywhere.
            assertThat(allText(wb)).doesNotContain(CHILD_FIRST).doesNotContain("Mehmet").doesNotContain(applicantEmail);
        }
    }

    // ---------------------------------------------------------------- summary.pdf

    @Test
    void summaryPdfIsAValidPdfWithTurkishTextAndNoPersonalData() throws Exception {
        String q = "from=" + today.minusDays(29) + "&to=" + today;
        MockHttpServletResponse res = ok(ownerA, "/api/v1/providers/" + providerA + "/exports/summary.pdf?" + q);
        assertThat(res.getContentType()).isEqualTo("application/pdf");
        assertThat(res.getHeader("Content-Disposition")).isEqualTo("attachment; filename=\"kursbul-ozet-rapor-" + today.minusDays(29) + "-" + today + ".pdf\"");
        byte[] bytes = res.getContentAsByteArray();
        assertThat(new String(bytes, 0, 5, StandardCharsets.ISO_8859_1)).isEqualTo("%PDF-");

        PdfReader reader = new PdfReader(bytes);
        assertThat(reader.getNumberOfPages()).isGreaterThanOrEqualTo(2);
        StringBuilder text = new StringBuilder();
        PdfTextExtractor extractor = new PdfTextExtractor(reader);
        for (int i = 1; i <= reader.getNumberOfPages(); i++) {
            text.append(extractor.getTextFromPage(i)).append('\n');
        }
        String t = text.toString();
        // Turkish letters survive (Helvetica with the Cp1254 encoding).
        assertThat(t).contains("Özet Rapor").contains("Görünürlük hunisi").contains("Başvurular ve kabul").contains("Red nedenleri").contains("Öğrenci devamı")
                .contains("Talep öne çıkanlar").contains("Fiyat karşılaştırması");
        assertThat(t).contains(providerAName); // ş ğ ı İ in the provider's name
        assertThat(t).contains(COURSE_NAME); // a course name from the stats tables
        // The report holds numbers about courses and no person.
        String raw = new String(bytes, StandardCharsets.ISO_8859_1);
        for (String secret : new String[]{CHILD_FIRST, CHILD_LAST, GUARDIAN_FIRST, GUARDIAN_LAST, "Mehmet", "Zeynep", "Fatma", "Astım", applicantEmail,
                applicantAccount, "+90555", "HYPERLINK"}) {
            assertThat(t).as("text: " + secret).doesNotContain(secret);
            assertThat(raw).as("bytes: " + secret).doesNotContain(secret);
        }
    }

    @Test
    void theReportGeneratorNeverGetsPersonalFields() {
        // The data model: the PDF service depends on the aggregate stats services only; no repository, entity or encryption bean.
        for (var f : com.kursbul.api.service.export.SummaryReportService.class.getDeclaredFields()) {
            String type = f.getType().getName();
            assertThat(type).doesNotStartWith("com.kursbul.api.repository").doesNotStartWith("com.kursbul.api.entity")
                    .doesNotContain("FieldEncryptor").doesNotContain("ApplicationMapper");
        }
    }
}
