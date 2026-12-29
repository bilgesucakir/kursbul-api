package com.kursbul.api.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.jayway.jsonpath.JsonPath;
import com.kursbul.api.support.ApplicationTestBase;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** Helpers of the equipment tests (doc 34): items, students, enrolments, calls, test files built with POI. All names are invented. */
abstract class EquipmentTestBase extends ApplicationTestBase {

    protected String base(Org org) {
        return "/api/v1/providers/" + org.providerId() + "/equipment";
    }

    protected MvcResult call(Login who, String method, String url, Object body) throws Exception {
        MockHttpServletRequestBuilder b = request(HttpMethod.valueOf(method), url);
        if (body != null) {
            b.contentType(MediaType.APPLICATION_JSON).content(body instanceof String s ? s : toJson(body));
        }
        return mvc.perform(who == null ? b : authed(b, who.token())).andReturn();
    }

    protected MvcResult upload(Login who, String url, String fileName, byte[] bytes) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", fileName, "application/octet-stream", bytes);
        return mvc.perform(multipart(url).file(file).header("Authorization", "Bearer " + who.token())).andReturn();
    }

    protected String ok(MvcResult r, int status) throws Exception {
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(status);
        return r.getResponse().getContentAsString();
    }

    protected String code(MvcResult r, int status) throws Exception {
        return read(ok(r, status), "$.code");
    }

    protected static <T> List<T> list(String json, String path) {
        return JsonPath.read(json, path);
    }

    protected static int num(String json, String path) {
        return ((Number) JsonPath.read(json, path)).intValue();
    }

    // ---------------------------------------------------------------- items

    protected Map<String, Object> item(String name, int quantity) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("quantity", quantity);
        return m;
    }

    /** Creates an item (201) and returns its id. */
    protected String create(Login who, Org org, String name, int quantity) throws Exception {
        return read(ok(call(who, "POST", base(org), item(name, quantity)), 201), "$.id");
    }

    protected String get(Login who, Org org, String itemId) throws Exception {
        return ok(call(who, "GET", base(org) + "/" + itemId, null), 200);
    }

    protected int total(Org org, String itemId) throws Exception {
        return num(get(org.owner(), org, itemId), "$.totalQuantity");
    }

    protected int available(Org org, String itemId) throws Exception {
        return num(get(org.owner(), org, itemId), "$.availableQuantity");
    }

    protected int out(Org org, String itemId) throws Exception {
        return num(get(org.owner(), org, itemId), "$.outQuantity");
    }

    protected Map<String, Object> share(String studentId, int quantity) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("studentId", studentId);
        m.put("quantity", quantity);
        return m;
    }

    protected Map<String, Object> give(boolean returnable, Object... shares) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("returnable", returnable);
        m.put("students", List.of(shares));
        return m;
    }

    protected MvcResult giveCall(Login who, Org org, String itemId, Map<String, Object> body) throws Exception {
        return call(who, "POST", base(org) + "/" + itemId + "/loans", body);
    }

    protected MvcResult takeBack(Login who, Org org, String itemId, String loanId, int quantity, String condition) throws Exception {
        return call(who, "POST", base(org) + "/" + itemId + "/loans/" + loanId + "/return", Map.of("quantity", quantity, "condition", condition));
    }

    protected List<String> adjustmentReasons(String itemId) {
        return jdbc.queryForList("select reason from equipment_adjustment where item_id = ?::uuid order by created_at, id", String.class, itemId);
    }

    protected List<String> actions(String providerId) {
        return jdbc.queryForList("select action from activity_log where provider_id = ?::uuid order by id", String.class, providerId);
    }

    // ---------------------------------------------------------------- students and enrolments

    protected String student(Login who, Org org, String first, String last) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", first);
        m.put("lastName", last);
        m.put("birthDate", birthYearsAgo(30));
        m.put("gender", "FEMALE");
        return read(ok(call(who, "POST", "/api/v1/providers/" + org.providerId() + "/students", m), 201), "$.id");
    }

    /** An enrolment inserted directly (end null = open). */
    protected void enrol(String studentId, String courseId, String end) {
        jdbc.update("insert into course_enrolment (id, course_id, student_id, start_date, end_date, source) values (?::uuid, ?::uuid, ?::uuid, '2026-01-01', ?::date, 'MANUAL')",
                UUID.randomUUID().toString(), courseId, studentId, end);
    }

    protected static String daysFromToday(int days) {
        return LocalDate.now().plusDays(days).toString();
    }

    // ---------------------------------------------------------------- files

    /** An .xlsx with the given rows (numbers as numeric cells). */
    protected static byte[] xlsx(Object[]... rows) throws IOException {
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            Sheet sheet = book.createSheet("Malzeme");
            int r = 0;
            for (Object[] values : rows) {
                Row row = sheet.createRow(r++);
                for (int c = 0; c < values.length; c++) {
                    Object v = values[c];
                    if (v == null) {
                        continue;
                    }
                    if (v instanceof Number n) {
                        row.createCell(c).setCellValue(n.doubleValue());
                    } else {
                        row.createCell(c).setCellValue(v.toString());
                    }
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            return out.toByteArray();
        }
    }

    protected static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    protected static Workbook book(byte[] bytes) throws IOException {
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            return WorkbookFactory.create(in);
        }
    }

    protected static List<String> texts(Row row) {
        DataFormatter f = new DataFormatter();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < row.getLastCellNum(); i++) {
            Cell c = row.getCell(i);
            out.add(c == null || c.getCellType() == org.apache.poi.ss.usermodel.CellType.BLANK ? null : f.formatCellValue(c)); // a list draws its line in empty cells too
        }
        return out;
    }
}
