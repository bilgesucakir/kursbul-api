package com.kursbul.api.equipment;

import static org.assertj.core.api.Assertions.assertThat;


import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpMethod;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;

/** The Malzeme upload (doc 34 section 5): template, check, confirm, and the limits. Test files are built in the tests, none is committed. */
class EquipmentImportApiTest extends EquipmentTestBase {

    private String imp(Org org) {
        return base(org) + "/import";
    }

    private static byte[] withBom(String text) {
        byte[] body = text.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[body.length + 3];
        out[0] = (byte) 0xEF;
        out[1] = (byte) 0xBB;
        out[2] = (byte) 0xBF;
        System.arraycopy(body, 0, out, 3, body.length);
        return out;
    }

    /** The confirm body made from a check answer: every row that is not an error, rows in {@code skipLines} switched to skip. */
    private Map<String, Object> confirmBody(String check, int... skipLines) {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> all = JsonPath.read(check, "$.rows");
        for (Map<String, Object> r : all) {
            if ("ERROR".equals(r.get("status"))) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            int line = ((Number) r.get("line")).intValue();
            row.put("line", line);
            row.put("name", r.get("name"));
            row.put("quantity", r.get("quantity"));
            row.put("note", r.get("note"));
            boolean skip = false;
            for (int s : skipLines) {
                skip |= s == line;
            }
            row.put("skip", skip);
            rows.add(row);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("checkToken", read(check, "$.checkToken"));
        body.put("rows", rows);
        return body;
    }

    private String check(Login who, Org org, String fileName, byte[] bytes) throws Exception {
        return ok(upload(who, imp(org) + "/check", fileName, bytes), 200);
    }

    private int itemCount(Org org) {
        return jdbc.queryForObject("select count(*) from equipment_item where provider_id = ?::uuid", Integer.class, org.providerId());
    }

    // ---------------------------------------------------------------- template

    @Test
    void theTemplatesDownloadInTurkishAndEnglishAndNeedNoPlanFeature() throws Exception {
        Org org = org();
        MockHttpServletResponse xlsx = call(org.staff(), "GET", imp(org) + "/template", null).getResponse();
        assertThat(xlsx.getStatus()).isEqualTo(200);
        assertThat(xlsx.getContentType()).contains("spreadsheetml");
        assertThat(xlsx.getHeader("Content-Disposition")).contains("kursbul-malzeme-sablonu.xlsx");
        try (Workbook wb = book(xlsx.getContentAsByteArray())) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(2);
            assertThat(wb.getSheetName(1)).isEqualTo("Açıklama");
            Sheet data = wb.getSheetAt(0);
            assertThat(texts(data.getRow(0))).containsExactly("Malzeme tipi", "Adet", "Not");
        }
        MockHttpServletResponse en = call(org.owner(), "GET", imp(org) + "/template?lang=en", null).getResponse();
        try (Workbook wb = book(en.getContentAsByteArray())) {
            assertThat(texts(wb.getSheetAt(0).getRow(0))).containsExactly("Item type", "Quantity", "Note");
        }
        MockHttpServletResponse csvTr = call(org.owner(), "GET", imp(org) + "/template?format=csv", null).getResponse();
        assertThat(csvTr.getStatus()).isEqualTo(200);
        assertThat(csvTr.getContentAsString(StandardCharsets.UTF_8)).contains("Malzeme tipi;Adet;Not");
        assertThat(csvTr.getHeader("Content-Disposition")).contains(".csv");
        MockHttpServletResponse csvEn = mvc.perform(authed(request(HttpMethod.GET, imp(org) + "/template?format=csv"), org.owner().token())
                .header("Accept-Language", "en-GB,en;q=0.8")).andReturn().getResponse();
        assertThat(csvEn.getContentAsString(StandardCharsets.UTF_8)).contains("Item type").contains("Quantity");
        // the template is a plain download for members only
        Org other = org();
        assertThat(code(call(other.owner(), "GET", imp(org) + "/template", null), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(null, "GET", imp(org) + "/template", null), 401)).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void theTemplateRoundTripsThroughTheCheck() throws Exception {
        Org org = org();
        byte[] csv = call(org.owner(), "GET", imp(org) + "/template?format=csv", null).getResponse().getContentAsByteArray();
        String json = check(org.owner(), org, "sablon.csv", csv);
        assertThat(read(json, "$.rows[0].name")).isEqualTo("Antrenman çantası");
        assertThat(num(json, "$.rows[0].quantity")).isEqualTo(50);
        assertThat(read(json, "$.rows[0].note")).isEqualTo("Siyah, logolu");
        byte[] xlsx = call(org.owner(), "GET", imp(org) + "/template", null).getResponse().getContentAsByteArray();
        assertThat(read(check(org.owner(), org, "sablon.xlsx", xlsx), "$.rows[0].status")).isEqualTo("NEW");
    }

    // ---------------------------------------------------------------- check

    @Test
    void checkReadsAnXlsxRowByRowAndSavesNothing() throws Exception {
        Org org = org();
        String forma = create(org.owner(), org, "Forma", 30);
        byte[] file = xlsx(
                new Object[] {"Malzeme tipi", "Adet", "Not"},
                new Object[] {" FORMA ", 20, "Yeni"},
                new Object[] {"Top", 12, null},
                new Object[] {"Düdük", "on", null},
                new Object[] {"", 4, null},
                new Object[] {"Kaleci eldiveni", 2.5, null});
        String json = check(org.staff(), org, "malzeme.xlsx", file);
        assertThat(num(json, "$.rowCount")).isEqualTo(5);
        assertThat(list(json, "$.rows[*].status")).containsExactly("EXISTS", "NEW", "ERROR", "ERROR", "ERROR");
        assertThat(num(json, "$.rows[0].line")).isEqualTo(2);
        assertThat(read(json, "$.rows[0].itemId")).isEqualTo(forma);
        assertThat(num(json, "$.rows[0].currentTotal")).isEqualTo(30);
        assertThat(num(json, "$.rows[0].newTotal")).isEqualTo(50);
        assertThat(read(json, "$.rows[1].name")).isEqualTo("Top");
        assertThat(num(json, "$.rows[1].newTotal")).isEqualTo(12);
        assertThat(read(json, "$.rows[2].errorCode")).isEqualTo("QUANTITY_NOT_A_NUMBER");
        assertThat(read(json, "$.rows[2].message")).isEqualTo("Satır 4: Adet bir sayı değil.");
        assertThat(read(json, "$.rows[3].errorCode")).isEqualTo("NAME_REQUIRED");
        assertThat(read(json, "$.rows[4].errorCode")).isEqualTo("QUANTITY_NOT_INTEGER");
        assertThat(num(json, "$.summary.newCount")).isEqualTo(1);
        assertThat(num(json, "$.summary.increaseCount")).isEqualTo(1);
        assertThat(num(json, "$.summary.errorCount")).isEqualTo(3);
        assertThat(num(json, "$.summary.increases[0].quantity")).isEqualTo(20);
        assertThat(JsonPath.<Boolean>read(json, "$.summary.canConfirm")).isTrue();
        assertThat(read(json, "$.checkToken")).hasSize(32);
        // nothing was saved
        assertThat(itemCount(org)).isEqualTo(1);
        assertThat(total(org, forma)).isEqualTo(30);
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment where item_id = ?::uuid", Integer.class, forma)).isEqualTo(1);
        // the English language gives English messages
        String en = ok(upload(org.owner(), imp(org) + "/check?lang=en", "malzeme.xlsx", file), 200);
        assertThat(read(en, "$.rows[2].message")).startsWith("Line 4:");
    }

    @Test
    void checkReadsCsvWithSemicolonCommaQuotesAndBom() throws Exception {
        Org org = org();
        String semicolon = check(org.owner(), org, "a.csv", withBom("Malzeme tipi;Adet;Not\r\nForma;30;\"Kırmızı; yeni\"\r\nTop;5;\r\n"));
        assertThat(list(semicolon, "$.rows[*].name")).containsExactly("Forma", "Top");
        assertThat(read(semicolon, "$.rows[0].note")).isEqualTo("Kırmızı; yeni");
        assertThat(list(semicolon, "$.rows[*].quantity")).containsExactly(30, 5);

        String comma = check(org.owner(), org, "b.csv", bytes("Item type,Quantity,Note\n\"Çanta, büyük\",7,\"Dedi ki \"\"tamam\"\"\"\n"));
        assertThat(read(comma, "$.rows[0].name")).isEqualTo("Çanta, büyük");
        assertThat(read(comma, "$.rows[0].note")).isEqualTo("Dedi ki \"tamam\"");
        assertThat(num(comma, "$.rows[0].quantity")).isEqualTo(7);
        // a note column is optional, columns may come in another order
        String order = check(org.owner(), org, "c.csv", bytes("Adet;Malzeme tipi\n3;Düdük\n"));
        assertThat(read(order, "$.rows[0].name")).isEqualTo("Düdük");
        assertThat(num(order, "$.rows[0].quantity")).isEqualTo(3);
        assertThat(itemCount(org)).isZero();
    }

    @Test
    void duplicateNamesInTheFileAreMergedAndTheMergeIsShown() throws Exception {
        Org org = org();
        String json = check(org.owner(), org, "d.csv", bytes("Malzeme tipi;Adet;Not\nForma;10;\nTop;1;\nforma ;5;\nFORMA;1;\n"));
        assertThat(num(json, "$.rowCount")).isEqualTo(4);
        assertThat(list(json, "$.rows[*].name")).containsExactly("Forma", "Top");
        assertThat(num(json, "$.rows[0].quantity")).isEqualTo(16);
        assertThat(list(json, "$.rows[0].mergedLines")).containsExactly(2, 4, 5);
        assertThat(num(json, "$.summary.mergedCount")).isEqualTo(1);
        assertThat(list(json, "$.summary.merged[0].lines")).containsExactly(2, 4, 5);
        assertThat(num(json, "$.summary.merged[0].quantity")).isEqualTo(16);
    }

    @Test
    void wrongHeadingsAndEmptyFilesAreClear400s() throws Exception {
        Org org = org();
        assertThat(code(upload(org.owner(), imp(org) + "/check", "x.csv", bytes("Ad;Sayı\nForma;3\n")), 400)).isEqualTo("EQUIPMENT_HEADINGS_INVALID");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "x.xlsx", xlsx(new Object[] {"Foo", "Bar"}, new Object[] {"a", 1})), 400))
                .isEqualTo("EQUIPMENT_HEADINGS_INVALID");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "x.csv", bytes("")), 400)).isEqualTo("FILE_REQUIRED");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "x.csv", bytes("Malzeme tipi;Adet\n")), 400)).isEqualTo("EQUIPMENT_FILE_EMPTY");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "x.xlsx", xlsx(new Object[] {"Malzeme tipi", "Adet"})), 400)).isEqualTo("EQUIPMENT_FILE_EMPTY");
        assertThat(code(call(org.owner(), "POST", imp(org) + "/check", null), 415)).isEqualTo("UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void theRowLimitSizeLimitAndFileTypeAreChecked() throws Exception {
        Org org = org();
        StringBuilder ok500 = new StringBuilder("Malzeme tipi;Adet\n");
        for (int i = 1; i <= 500; i++) {
            ok500.append("Tip ").append(i).append(';').append(i).append('\n');
        }
        assertThat(num(check(org.owner(), org, "ok.csv", bytes(ok500.toString())), "$.summary.newCount")).isEqualTo(500);
        assertThat(code(upload(org.owner(), imp(org) + "/check", "many.csv", bytes(ok500 + "Tip 501;1\n")), 400)).isEqualTo("EQUIPMENT_TOO_MANY_ROWS");

        Object[][] rows = new Object[502][];
        rows[0] = new Object[] {"Malzeme tipi", "Adet"};
        for (int i = 1; i < rows.length; i++) {
            rows[i] = new Object[] {"Tip " + i, 1};
        }
        assertThat(code(upload(org.owner(), imp(org) + "/check", "many.xlsx", xlsx(rows)), 400)).isEqualTo("EQUIPMENT_TOO_MANY_ROWS");

        // more than 1 MB is refused before anything is parsed (and not even a valid header can save it)
        byte[] big = new byte[1024 * 1024 + 1];
        java.util.Arrays.fill(big, (byte) 'a');
        assertThat(code(upload(org.owner(), imp(org) + "/check", "big.csv", big), 413)).isEqualTo("EQUIPMENT_FILE_TOO_LARGE");

        // a text file renamed .xlsx, a zip renamed .csv, other extensions
        assertThat(code(upload(org.owner(), imp(org) + "/check", "fake.xlsx", bytes("Malzeme tipi;Adet\nForma;3\n")), 400)).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "zip.csv", xlsx(new Object[] {"Malzeme tipi", "Adet"}, new Object[] {"a", 1})), 400))
                .isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "old.xls", bytes("x")), 400)).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(upload(org.owner(), imp(org) + "/check", "noext", bytes("x")), 400)).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        byte[] zipOnly = new byte[] {'P', 'K', 3, 4, 0, 0, 0, 0};
        assertThat(code(upload(org.owner(), imp(org) + "/check", "broken.xlsx", zipOnly), 400)).isIn("EQUIPMENT_FILE_UNREADABLE", "EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(itemCount(org)).isZero();
    }

    @Test
    void formulaCellsAreNotEvaluatedOnlyTheStoredValueIsRead() throws Exception {
        Org org = org();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            Sheet s = book.createSheet("A");
            s.createRow(0).createCell(0).setCellValue("Malzeme tipi");
            s.getRow(0).createCell(1).setCellValue("Adet");
            s.createRow(1).createCell(0).setCellValue("Forma");
            s.getRow(1).createCell(1).setCellFormula("40+10"); // never calculated: no cached value
            s.createRow(2).createCell(0).setCellValue("Top");
            s.getRow(2).createCell(1).setCellValue(4);
            book.createSheet("Second").createRow(0).createCell(0).setCellValue("ignored");
            book.write(out);
        }
        String json = check(org.owner(), org, "f.xlsx", out.toByteArray());
        assertThat(read(json, "$.rows[0].status")).isEqualTo("ERROR");
        assertThat(read(json, "$.rows[0].errorCode")).isEqualTo("QUANTITY_REQUIRED");
        assertThat(num(json, "$.rows[1].quantity")).isEqualTo(4);
        assertThat(num(json, "$.rowCount")).isEqualTo(2);
    }

    @Test
    void checkIsLimitedPerKurumPerHour() throws Exception {
        Org org = org();
        Org other = org();
        byte[] csv = bytes("Malzeme tipi;Adet\nForma;1\n");
        for (int i = 0; i < 30; i++) {
            ok(upload(org.owner(), imp(org) + "/check", "a.csv", csv), 200);
        }
        assertThat(code(upload(org.staff(), imp(org) + "/check", "a.csv", csv), 429)).isEqualTo("TOO_MANY_REQUESTS");
        // another kurum has its own bucket
        ok(upload(other.owner(), imp(other) + "/check", "a.csv", csv), 200);
    }

    // ---------------------------------------------------------------- confirm

    @Test
    void confirmSavesNewTypesAndIncreasesInOneGoAndAnswersWithCounts() throws Exception {
        Org org = org();
        String forma = create(org.owner(), org, "Forma", 30);
        String json = check(org.owner(), org, "m.csv", bytes("Malzeme tipi;Adet;Not\nForma;20;Sipariş 7\nTop;12;Beyaz\nDüdük;3;\nKale;0;\n"));
        // switch "Düdük" (line 4) to skip
        String res = ok(call(org.staff(), "POST", imp(org) + "/confirm", confirmBody(json, 4)), 200);
        assertThat(num(res, "$.createdCount")).isEqualTo(2); // Top and Kale
        assertThat(num(res, "$.increasedCount")).isEqualTo(1);
        assertThat(num(res, "$.skippedCount")).isEqualTo(1);
        assertThat(num(res, "$.unchangedCount")).isZero();
        assertThat(JsonPath.<Number>read(res, "$.addedQuantity").longValue()).isEqualTo(32L);

        assertThat(total(org, forma)).isEqualTo(50);
        assertThat(jdbc.queryForObject("select count(*) from equipment_item where provider_id = ?::uuid and name_key = 'düdük'", Integer.class, org.providerId())).isZero();
        assertThat(jdbc.queryForObject("select total_quantity from equipment_item where provider_id = ?::uuid and name_key = 'top'", Integer.class, org.providerId()))
                .isEqualTo(12);
        assertThat(jdbc.queryForObject("select note from equipment_item where provider_id = ?::uuid and name_key = 'top'", String.class, org.providerId())).isEqualTo("Beyaz");
        assertThat(adjustmentReasons(forma)).containsExactly("PURCHASED", "EXCEL_IMPORT");
        assertThat(jdbc.queryForObject("select note from equipment_adjustment where item_id = ?::uuid and reason = 'EXCEL_IMPORT'", String.class, forma)).isEqualTo("Sipariş 7");
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment a join equipment_item i on i.id = a.item_id where i.provider_id = ?::uuid and a.reason = 'EXCEL_IMPORT'",
                Integer.class, org.providerId())).isEqualTo(2); // Forma and Top; Kale has 0 pieces
        assertThat(actions(org.providerId())).contains("EQUIPMENT_IMPORTED");
        String details = jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'EQUIPMENT_IMPORTED'", String.class, org.providerId());
        assertThat(details).doesNotContain("Forma").doesNotContain("Sipariş").doesNotContain("Beyaz");
    }

    @Test
    void ifTheStockChangedBetweenCheckAndConfirmNothingIsSavedAndAFreshSummaryComesBack() throws Exception {
        Org org = org();
        String forma = create(org.owner(), org, "Forma", 30);
        String json = check(org.owner(), org, "m.csv", bytes("Malzeme tipi;Adet\nForma;20\nTop;5\n"));
        // somebody adds 5 pieces meanwhile
        ok(call(org.staff(), "POST", base(org) + "/" + forma + "/increase", Map.of("quantity", 5)), 200);

        MvcResult r = call(org.owner(), "POST", imp(org) + "/confirm", confirmBody(json));
        String body = ok(r, 409);
        assertThat(read(body, "$.code")).isEqualTo("EQUIPMENT_STOCK_CHANGED");
        assertThat(num(body, "$.details.check.rows[0].currentTotal")).isEqualTo(35);
        assertThat(num(body, "$.details.check.rows[0].newTotal")).isEqualTo(55);
        assertThat(read(body, "$.details.check.checkToken")).isNotEqualTo(read(json, "$.checkToken")).hasSize(32);
        assertThat(total(org, forma)).isEqualTo(35);
        assertThat(itemCount(org)).isEqualTo(1);

        // the fresh summary is enough to confirm
        Map<String, Object> again = confirmBody(toJson(JsonPath.read(body, "$.details.check")));
        String res = ok(call(org.owner(), "POST", imp(org) + "/confirm", again), 200);
        assertThat(num(res, "$.createdCount")).isEqualTo(1);
        assertThat(num(res, "$.increasedCount")).isEqualTo(1);
        assertThat(total(org, forma)).isEqualTo(55);
        // the same confirm twice: the totals moved, so the old token is stale
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", again), 409)).isEqualTo("EQUIPMENT_STOCK_CHANGED");
        assertThat(total(org, forma)).isEqualTo(55);
    }

    @Test
    void aNewTypeCreatedMeanwhileAlsoChangesTheFingerprint() throws Exception {
        Org org = org();
        String json = check(org.owner(), org, "m.csv", bytes("Malzeme tipi;Adet\nTop;5\n"));
        create(org.staff(), org, "TOP", 2);
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", confirmBody(json)), 409)).isEqualTo("EQUIPMENT_STOCK_CHANGED");
        assertThat(itemCount(org)).isEqualTo(1);
    }

    @Test
    void confirmChecksTheBodyAgain() throws Exception {
        Org org = org();
        String json = check(org.owner(), org, "m.csv", bytes("Malzeme tipi;Adet\nForma;5\n"));
        // a changed row: the token no longer matches
        Map<String, Object> body = confirmBody(json);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) body.get("rows");
        rows.get(0).put("name", "Başka");
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", body), 409)).isEqualTo("EQUIPMENT_STOCK_CHANGED");
        // everything skipped
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", confirmBody(json, 2)), 400)).isEqualTo("EQUIPMENT_NOTHING_TO_IMPORT");
        // a bad row, an empty list, a missing token
        rows.get(0).put("name", "Forma");
        rows.get(0).put("quantity", -1);
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", body), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", Map.of("checkToken", "x", "rows", List.of())), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", imp(org) + "/confirm", Map.of("rows", List.of())), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(itemCount(org)).isZero();
    }

    @Test
    void anOutsiderCannotCheckOrConfirmAndTheFileIsNeverStored() throws Exception {
        Org org = org();
        Org other = org();
        byte[] csv = bytes("Malzeme tipi;Adet\nForma;1\n");
        assertThat(code(upload(other.owner(), imp(org) + "/check", "a.csv", csv), 403)).isEqualTo("FORBIDDEN");
        assertThat(code(call(other.owner(), "POST", imp(org) + "/confirm", Map.of("checkToken", "x", "rows", List.of(Map.of("line", 2, "name", "A", "quantity", 1, "skip", false)))), 403))
                .isEqualTo("FORBIDDEN");
        assertThat(code(call(null, "POST", imp(org) + "/confirm", Map.of("checkToken", "x", "rows", List.of(Map.of("line", 2, "name", "A", "quantity", 1, "skip", false)))), 401))
                .isEqualTo("UNAUTHENTICATED");
    }
}
