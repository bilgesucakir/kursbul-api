package com.kursbul.api.equipment;

import com.kursbul.api.util.export.WorkbookAssertions;
import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Equipment, Malzeme takibi (doc 34): types, name matching, stock changes, giving out and taking back, history, lists, rules of access, the log, the Excel
 * export, "download my data" and the cascades. One shared Spring context (the same as the other provider tests).
 */
class EquipmentApiTest extends EquipmentTestBase {

    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    // ---------------------------------------------------------------- create, matching, increase

    @Test
    void createsATypeWithItsNumbersAndAnAdjustmentThatExplainsTheQuantity() throws Exception {
        Org org = org();
        String json = ok(call(org.owner(), "POST", base(org), Map.of("name", "  Forma ", "quantity", 30, "note", " Kırmızı ")), 201);
        assertThat(read(json, "$.name")).isEqualTo("Forma");
        assertThat(read(json, "$.note")).isEqualTo("Kırmızı");
        assertThat(num(json, "$.totalQuantity")).isEqualTo(30);
        assertThat(num(json, "$.outQuantity")).isZero();
        assertThat(num(json, "$.availableQuantity")).isEqualTo(30);
        String id = read(json, "$.id");
        assertThat(adjustmentReasons(id)).containsExactly("PURCHASED");
        assertThat(jdbc.queryForObject("select name_key from equipment_item where id = ?::uuid", String.class, id)).isEqualTo("forma");

        // quantity 0 is a type without an adjustment
        String zero = create(org.owner(), org, "Boş", 0);
        assertThat(adjustmentReasons(zero)).isEmpty();
        assertThat(total(org, zero)).isZero();
    }

    @Test
    void aDuplicateNameIs409WithTheExistingItemInTheErrorBody() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 30);
        for (String again : List.of("Forma", "forma", " FORMA ", "FORMA")) {
            MvcResult r = call(org.owner(), "POST", base(org), item(again, 5));
            String body = ok(r, 409);
            assertThat(read(body, "$.code")).isEqualTo("EQUIPMENT_ALREADY_EXISTS");
            assertThat(read(body, "$.details.existing.id")).isEqualTo(id);
            assertThat(read(body, "$.details.existing.name")).isEqualTo("Forma");
            assertThat(num(body, "$.details.existing.totalQuantity")).isEqualTo(30);
        }
        assertThat(total(org, id)).isEqualTo(30);
        assertThat(jdbc.queryForObject("select count(*) from equipment_item where provider_id = ?::uuid", Integer.class, org.providerId())).isEqualTo(1);
        // an error without details has no details field at all
        assertThat(ok(call(org.owner(), "GET", base(org) + "/" + java.util.UUID.randomUUID(), null), 404)).doesNotContain("details");
    }

    @Test
    void nameMatchingKeepsInnerSpacesAndAccentsAndUsesTheTurkishRules() throws Exception {
        Org org = org();
        create(org.owner(), org, "Antrenman çantası", 1);
        ok(call(org.owner(), "POST", base(org), item("Antrenman çantaları", 1)), 201); // a different type
        assertThat(code(call(org.owner(), "POST", base(org), item("ANTRENMAN ÇANTASI", 1)), 409)).isEqualTo("EQUIPMENT_ALREADY_EXISTS");

        create(org.owner(), org, "İp", 1);
        assertThat(code(call(org.owner(), "POST", base(org), item("ip", 1)), 409)).isEqualTo("EQUIPMENT_ALREADY_EXISTS");
        assertThat(code(call(org.owner(), "POST", base(org), item("İP", 1)), 409)).isEqualTo("EQUIPMENT_ALREADY_EXISTS");

        create(org.owner(), org, "ISI", 1); // key "ısı"
        ok(call(org.owner(), "POST", base(org), item("isi", 1)), 201); // key "isi": another type
        assertThat(code(call(org.owner(), "POST", base(org), item("ısı", 1)), 409)).isEqualTo("EQUIPMENT_ALREADY_EXISTS");

        create(org.owner(), org, "Krampon 38", 1);
        ok(call(org.owner(), "POST", base(org), item("Krampon  38", 1)), 201); // two spaces inside: another type
        create(org.owner(), org, "Kaval corap", 1);
        ok(call(org.owner(), "POST", base(org), item("Kaval çorap", 1)), 201);
    }

    @Test
    void theSameNameInTwoKurumsIsFine() throws Exception {
        Org a = org();
        Org b = org();
        create(a.owner(), a, "Forma", 5);
        create(b.owner(), b, "Forma", 7);
    }

    @Test
    void increaseAddsPiecesWithTheReasonPurchasedAndAnswersOldAndNewTotal() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 30);
        String json = ok(call(org.staff(), "POST", base(org) + "/" + id + "/increase", Map.of("quantity", 20, "note", "Yeni sipariş")), 200);
        assertThat(num(json, "$.oldTotal")).isEqualTo(30);
        assertThat(num(json, "$.newTotal")).isEqualTo(50);
        assertThat(num(json, "$.item.totalQuantity")).isEqualTo(50);
        assertThat(adjustmentReasons(id)).containsExactly("PURCHASED", "PURCHASED");
        assertThat(jdbc.queryForObject("select total_after from equipment_adjustment where item_id = ?::uuid order by created_at desc, id desc limit 1", Integer.class, id))
                .isEqualTo(50);
        for (Object bad : List.of(0, -1, 1_000_001)) {
            assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/increase", Map.of("quantity", bad)), 400)).isEqualTo("VALIDATION_FAILED");
        }
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/increase", "{\"quantity\":5,\"total\":9}"), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(total(org, id)).isEqualTo(50);
    }

    @Test
    void theTotalHasACap() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Çok", 1_000_000);
        for (int i = 0; i < 9; i++) {
            ok(call(org.owner(), "POST", base(org) + "/" + id + "/increase", Map.of("quantity", 1_000_000)), 200);
        }
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/increase", Map.of("quantity", 1)), 400)).isEqualTo("EQUIPMENT_TOTAL_TOO_LARGE");
    }

    @Test
    void namesAndNotesAreValidated() throws Exception {
        Org org = org();
        assertThat(code(call(org.owner(), "POST", base(org), item("a".repeat(101), 1)), 400)).isEqualTo("EQUIPMENT_NAME_INVALID");
        assertThat(code(call(org.owner(), "POST", base(org), item("   ", 1)), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", base(org), "{\"name\":\"a\\u0001b\",\"quantity\":1}"), 400)).isEqualTo("EQUIPMENT_NAME_INVALID");
        assertThat(code(call(org.owner(), "POST", base(org), item("Forma", -1)), 400)).isEqualTo("VALIDATION_FAILED");
        Map<String, Object> longNote = item("Forma", 1);
        longNote.put("note", "n".repeat(501));
        assertThat(code(call(org.owner(), "POST", base(org), longNote), 400)).isEqualTo("EQUIPMENT_NOTE_INVALID");
        assertThat(code(call(org.owner(), "POST", base(org), "{\"name\":\"Forma\",\"quantity\":1,\"nameKey\":\"x\"}"), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(jdbc.queryForObject("select count(*) from equipment_item where provider_id = ?::uuid", Integer.class, org.providerId())).isZero();
    }

    // ---------------------------------------------------------------- list, edit, delete

    @Test
    void theListShowsTotalOutAndAvailableAndSearchesByName() throws Exception {
        Org org = org();
        String bag = create(org.owner(), org, "Antrenman çantası", 50);
        String ball = create(org.owner(), org, "Top", 12);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        ok(giveCall(org.owner(), org, bag, give(true, share(s, 32))), 201);
        String json = ok(call(org.staff(), "GET", base(org), null), 200);
        assertThat(list(json, "$.items[*].name")).containsExactly("Antrenman çantası", "Top");
        assertThat(num(json, "$.items[0].totalQuantity")).isEqualTo(50);
        assertThat(num(json, "$.items[0].outQuantity")).isEqualTo(32);
        assertThat(num(json, "$.items[0].availableQuantity")).isEqualTo(18);
        assertThat(num(json, "$.items[1].availableQuantity")).isEqualTo(12);
        assertThat(num(json, "$.totalElements")).isEqualTo(2);

        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?q=ÇANTA", null), 200), "$.items[*].id")).containsExactly(bag);
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?q=to", null), 200), "$.items[*].id")).containsExactly(ball);
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?q=%25", null), 200), "$.items[*].id")).isEmpty(); // a percent sign is literal
        assertThat(code(call(org.owner(), "GET", base(org) + "?size=201", null), 400)).isEqualTo("VALIDATION_FAILED");

        create(org.owner(), org, "Yelek", 12);
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?sort=NAME_DESC", null), 200), "$.items[*].name")).containsExactly("Yelek", "Top", "Antrenman çantası");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?sort=TOTAL_ASC", null), 200), "$.items[*].name")).containsExactly("Top", "Yelek", "Antrenman çantası");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "?sort=TOTAL_DESC&q=e", null), 200), "$.items[*].name")).containsExactly("Antrenman çantası", "Yelek");
        assertThat(code(call(org.owner(), "GET", base(org) + "?sort=PRICE", null), 400)).isEqualTo("INVALID_REQUEST");
    }

    @Test
    void editChangesNameAndNoteWithTheVersionAndKeepsTheNameKeyUnique() throws Exception {
        Org org = org();
        String a = create(org.owner(), org, "Forma", 5);
        create(org.owner(), org, "Top", 5);
        int version = num(get(org.owner(), org, a), "$.version");

        String json = ok(call(org.staff(), "PUT", base(org) + "/" + a, Map.of("version", version, "name", "FORMA (kırmızı)", "note", "yeni")), 200);
        assertThat(read(json, "$.name")).isEqualTo("FORMA (kırmızı)");
        assertThat(num(json, "$.version")).isGreaterThan(version);
        // the stale version is refused
        assertThat(code(call(org.owner(), "PUT", base(org) + "/" + a, Map.of("version", version, "name", "Forma 2")), 409)).isEqualTo("STALE_VERSION");
        int v2 = num(json, "$.version");
        // renaming onto another type's name is refused
        MvcResult dup = call(org.owner(), "PUT", base(org) + "/" + a, Map.of("version", v2, "name", " TOP "));
        assertThat(read(ok(dup, 409), "$.code")).isEqualTo("EQUIPMENT_ALREADY_EXISTS");
        assertThat(read(dup.getResponse().getContentAsString(), "$.details.existing.name")).isEqualTo("Top");
        // only the case of its own name changes: allowed
        ok(call(org.owner(), "PUT", base(org) + "/" + a, Map.of("version", v2, "name", "forma (KIRMIZI)")), 200);
        assertThat(jdbc.queryForObject("select name_key from equipment_item where id = ?::uuid", String.class, a)).isEqualTo("forma (kırmızı)");
        assertThat(code(call(org.owner(), "PUT", base(org) + "/" + a, Map.of("name", "x")), 400)).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void anItemIsDeletedOnlyWhenNothingWasEverGivenOut() throws Exception {
        Org org = org();
        String never = create(org.owner(), org, "Hiç verilmedi", 4);
        String given = create(org.owner(), org, "Verildi", 4);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        String loan = read(ok(giveCall(org.owner(), org, given, give(true, share(s, 1))), 201), "$.loans[0].id");
        ok(takeBack(org.owner(), org, given, loan, 1, "SAGLAM"), 200); // everything is back, but it was given out once

        assertThat(code(call(org.owner(), "DELETE", base(org) + "/" + given, null), 409)).isEqualTo("EQUIPMENT_HAS_LOANS");
        assertThat(total(org, given)).isEqualTo(4);
        ok(call(org.staff(), "DELETE", base(org) + "/" + never, null), 204);
        assertThat(code(call(org.owner(), "GET", base(org) + "/" + never, null), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment where item_id = ?::uuid", Integer.class, never)).isZero();
        assertThat(code(call(org.owner(), "DELETE", base(org) + "/" + never, null), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");
    }

    // ---------------------------------------------------------------- decreases and the loan floor

    @Test
    void decreasesNeedAReasonAndTheTotalNeverGoesBelowWhatIsOutOnLoan() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        ok(giveCall(org.owner(), org, id, give(true, share(s, 6))), 201);
        String adj = base(org) + "/" + id + "/adjustments";

        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", -5, "reason", "LOST")), 409)).isEqualTo("EQUIPMENT_BELOW_OUT");
        assertThat(total(org, id)).isEqualTo(10);
        String json = ok(call(org.owner(), "POST", adj, Map.of("delta", -4, "reason", "LOST", "note", "Kayıp")), 200);
        assertThat(num(json, "$.oldTotal")).isEqualTo(10);
        assertThat(num(json, "$.newTotal")).isEqualTo(6);
        assertThat(num(json, "$.item.availableQuantity")).isZero();
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", -1, "reason", "DAMAGED")), 409)).isEqualTo("EQUIPMENT_BELOW_OUT");

        // a count correction may go up, but not below the loan either
        ok(call(org.owner(), "POST", adj, Map.of("delta", 3, "reason", "COUNT_CORRECTION")), 200);
        assertThat(total(org, id)).isEqualTo(9);
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", -4, "reason", "COUNT_CORRECTION")), 409)).isEqualTo("EQUIPMENT_BELOW_OUT");
        ok(call(org.owner(), "POST", adj, Map.of("delta", -3, "reason", "DAMAGED")), 200);
        assertThat(total(org, id)).isEqualTo(6);
        assertThat(adjustmentReasons(id)).containsExactly("PURCHASED", "LOST", "COUNT_CORRECTION", "DAMAGED");

        // wrong shapes
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", 2, "reason", "LOST")), 400)).isEqualTo("EQUIPMENT_DELTA_INVALID");
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", 2, "reason", "DAMAGED")), 400)).isEqualTo("EQUIPMENT_DELTA_INVALID");
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", 0, "reason", "COUNT_CORRECTION")), 400)).isEqualTo("EQUIPMENT_DELTA_INVALID");
        for (String reason : List.of("PURCHASED", "EXCEL_IMPORT", "GIVEN_AWAY", "LOST_ON_RETURN")) {
            assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", -1, "reason", reason)), 400)).isEqualTo("EQUIPMENT_REASON_INVALID");
        }
        assertThat(code(call(org.owner(), "POST", adj, Map.of("delta", -1, "reason", "STOLEN")), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(total(org, id)).isEqualTo(6);
    }

    @Test
    void aCountCorrectionCannotMakeTheTotalNegative() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 2);
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/adjustments", Map.of("delta", -3, "reason", "COUNT_CORRECTION")), 409))
                .isEqualTo("EQUIPMENT_BELOW_OUT");
        assertThat(total(org, id)).isEqualTo(2);
    }

    // ---------------------------------------------------------------- give out

    @Test
    void givingOutReturnableAndNonReturnableChangesTheNumbersTheRightWay() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String ali = student(org.owner(), org, "Ali", "Demir");

        // Geri alınacak: out goes up, the total stays
        String json = ok(giveCall(org.staff(), org, id, give(true, share(ece, 3), share(ali, 2))), 201);
        assertThat(list(json, "$.loans[*].status")).containsExactly("OPEN", "OPEN");
        assertThat(num(json, "$.item.totalQuantity")).isEqualTo(10);
        assertThat(num(json, "$.item.outQuantity")).isEqualTo(5);
        assertThat(num(json, "$.item.availableQuantity")).isEqualTo(5);
        assertThat(list(json, "$.loans[*].firstName")).containsExactly("Ece", "Ali");

        // Geri alınmayacak: the total goes down by an automatic adjustment
        String away = ok(giveCall(org.owner(), org, id, give(false, share(ece, 2))), 201);
        assertThat(read(away, "$.loans[0].status")).isEqualTo("GIVEN_AWAY");
        assertThat(num(away, "$.loans[0].outstandingQuantity")).isZero();
        assertThat(num(away, "$.item.totalQuantity")).isEqualTo(8);
        assertThat(num(away, "$.item.outQuantity")).isEqualTo(5);
        assertThat(num(away, "$.item.availableQuantity")).isEqualTo(3);
        assertThat(adjustmentReasons(id)).containsExactly("PURCHASED", "GIVEN_AWAY");
        assertThat(jdbc.queryForObject("select delta from equipment_adjustment where item_id = ?::uuid and reason = 'GIVEN_AWAY'", Integer.class, id)).isEqualTo(-2);
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment where item_id = ?::uuid and loan_id is not null", Integer.class, id)).isEqualTo(1);

        // a non-returnable loan has nothing to take back
        String awayLoan = read(away, "$.loans[0].id");
        assertThat(code(takeBack(org.owner(), org, id, awayLoan, 1, "SAGLAM"), 409)).isEqualTo("EQUIPMENT_LOAN_NOT_RETURNABLE");
    }

    @Test
    void aGiveOutLargerThanWhatIsAvailableIsRefusedAndNothingIsSaved() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 5);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String ali = student(org.owner(), org, "Ali", "Demir");
        ok(giveCall(org.owner(), org, id, give(true, share(ece, 3))), 201);

        // 2 available: Ece 1 + Ali 2 is 3 together -> nothing at all
        MvcResult r = giveCall(org.owner(), org, id, give(true, share(ece, 1), share(ali, 2)));
        String body = ok(r, 409);
        assertThat(read(body, "$.code")).isEqualTo("EQUIPMENT_NOT_AVAILABLE");
        assertThat(num(body, "$.details.availableQuantity")).isEqualTo(2);
        assertThat(num(body, "$.details.requestedQuantity")).isEqualTo(3);
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where item_id = ?::uuid", Integer.class, id)).isEqualTo(1);
        assertThat(code(giveCall(org.owner(), org, id, give(false, share(ece, 3))), 409)).isEqualTo("EQUIPMENT_NOT_AVAILABLE");
        assertThat(total(org, id)).isEqualTo(5);
        // exactly what is available works
        ok(giveCall(org.owner(), org, id, give(true, share(ali, 2))), 201);
        assertThat(available(org, id)).isZero();
        assertThat(code(giveCall(org.owner(), org, id, give(true, share(ali, 1))), 409)).isEqualTo("EQUIPMENT_NOT_AVAILABLE");
    }

    @Test
    void giveOutChecksStudentsDatesAndShape() throws Exception {
        Org org = org();
        Org other = org();
        String id = create(org.owner(), org, "Forma", 10);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String foreign = student(other.owner(), other, "Ben", "Yabancı");

        assertThat(code(giveCall(org.owner(), org, id, give(true, share(foreign, 1))), 404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(code(giveCall(org.owner(), org, id, give(true, share(java.util.UUID.randomUUID().toString(), 1))), 404)).isEqualTo("STUDENT_NOT_FOUND");
        assertThat(code(giveCall(org.owner(), org, id, give(true, share(ece, 1), share(ece, 2))), 400)).isEqualTo("EQUIPMENT_DUPLICATE_STUDENT");
        assertThat(code(giveCall(org.owner(), org, id, give(true)), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(giveCall(org.owner(), org, id, give(true, share(ece, 0))), 400)).isEqualTo("VALIDATION_FAILED");

        Map<String, Object> future = give(true, share(ece, 1));
        future.put("givenOn", daysFromToday(2));
        assertThat(code(giveCall(org.owner(), org, id, future), 400)).isEqualTo("EQUIPMENT_DATE_INVALID");
        Map<String, Object> early = give(true, share(ece, 1));
        early.put("givenOn", daysFromToday(-5));
        early.put("expectedBackOn", daysFromToday(-9));
        assertThat(code(giveCall(org.owner(), org, id, early), 400)).isEqualTo("EQUIPMENT_DATE_INVALID");
        Map<String, Object> forGood = give(false, share(ece, 1));
        forGood.put("expectedBackOn", daysFromToday(3));
        assertThat(code(giveCall(org.owner(), org, id, forGood), 400)).isEqualTo("EQUIPMENT_DATE_INVALID");
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where item_id = ?::uuid", Integer.class, id)).isZero();

        Map<String, Object> noReturnable = new LinkedHashMap<>();
        noReturnable.put("students", List.of(share(ece, 1)));
        assertThat(code(giveCall(org.owner(), org, id, noReturnable), 400)).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void aWholeCourseGetsTheSameQuantityEachAndOnlyOpenEnrolmentsCount() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        String id = create(org.owner(), org, "Forma", 7);
        String ayse = student(org.owner(), org, "Ayşe", "Kaya");
        String bora = student(org.owner(), org, "Bora", "Demir");
        String cem = student(org.owner(), org, "Cem", "Er");
        String gone = student(org.owner(), org, "Dilek", "Ay");
        String none = student(org.owner(), org, "Ela", "Su"); // not in the course
        enrol(ayse, course, null);
        enrol(bora, course, null);
        enrol(cem, course, null);
        enrol(gone, course, "2026-03-01"); // ended
        Map<String, Object> req = Map.of("courseId", course, "quantity", 2, "returnable", true);

        // 3 x 2 = 6 of 7
        String json = ok(call(org.owner(), "POST", base(org) + "/" + id + "/loans/course", req), 201);
        assertThat(list(json, "$.loans[*].firstName")).containsExactly("Ayşe", "Bora", "Cem");
        assertThat(list(json, "$.loans[*].quantity")).containsExactly(2, 2, 2);
        assertThat(num(json, "$.item.outQuantity")).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where student_id in (?::uuid, ?::uuid)", Integer.class, gone, none)).isZero();
        // a second round does not fit (1 left), nothing is saved
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/loans/course", req), 409)).isEqualTo("EQUIPMENT_NOT_AVAILABLE");
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where item_id = ?::uuid", Integer.class, id)).isEqualTo(3);

        // non-returnable to the whole course lowers the total
        String id2 = create(org.owner(), org, "Rozet", 10);
        ok(call(org.owner(), "POST", base(org) + "/" + id2 + "/loans/course", Map.of("courseId", course, "quantity", 1, "returnable", false)), 201);
        assertThat(total(org, id2)).isEqualTo(7);
        assertThat(adjustmentReasons(id2)).containsExactly("PURCHASED", "GIVEN_AWAY", "GIVEN_AWAY", "GIVEN_AWAY");

        // an empty course, a course of another kurum, an unknown course
        String empty = course(org, "SPORTS", null);
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id2 + "/loans/course", Map.of("courseId", empty, "quantity", 1, "returnable", true)), 400))
                .isEqualTo("EQUIPMENT_COURSE_HAS_NO_STUDENTS");
        Org other = org();
        String foreignCourse = course(other, "SPORTS", null);
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id2 + "/loans/course", Map.of("courseId", foreignCourse, "quantity", 1, "returnable", true)), 404))
                .isEqualTo("COURSE_NOT_FOUND");
    }

    // ---------------------------------------------------------------- take back

    @Test
    void partialReturnsAndALostReturnWorkOutTheNumbers() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String loan = read(ok(giveCall(org.owner(), org, id, give(true, share(ece, 5))), 201), "$.loans[0].id");

        // 2 back in good shape: the loan stays open with 3
        String r1 = ok(takeBack(org.staff(), org, id, loan, 2, "SAGLAM"), 200);
        assertThat(read(r1, "$.loan.status")).isEqualTo("OPEN");
        assertThat(num(r1, "$.loan.returnedQuantity")).isEqualTo(2);
        assertThat(num(r1, "$.loan.outstandingQuantity")).isEqualTo(3);
        assertThat(num(r1, "$.item.outQuantity")).isEqualTo(3);
        assertThat(num(r1, "$.item.totalQuantity")).isEqualTo(10);

        // 2 lost: they leave the loan and the total
        String r2 = ok(takeBack(org.owner(), org, id, loan, 2, "KAYIP"), 200);
        assertThat(num(r2, "$.loan.lostQuantity")).isEqualTo(2);
        assertThat(read(r2, "$.loan.returnCondition")).isEqualTo("KAYIP");
        assertThat(num(r2, "$.item.totalQuantity")).isEqualTo(8);
        assertThat(num(r2, "$.item.outQuantity")).isEqualTo(1);
        assertThat(num(r2, "$.item.availableQuantity")).isEqualTo(7);
        assertThat(adjustmentReasons(id)).containsExactly("PURCHASED", "LOST_ON_RETURN");
        assertThat(jdbc.queryForObject("select delta from equipment_adjustment where item_id = ?::uuid and reason = 'LOST_ON_RETURN'", Integer.class, id)).isEqualTo(-2);

        // more than what is held is refused, then the last piece comes back damaged (the total does not change: the kurum adjusts that by hand)
        assertThat(code(takeBack(org.owner(), org, id, loan, 2, "SAGLAM"), 409)).isEqualTo("EQUIPMENT_RETURN_TOO_MANY");
        String r3 = ok(takeBack(org.owner(), org, id, loan, 1, "HASARLI"), 200);
        assertThat(read(r3, "$.loan.status")).isEqualTo("RETURNED");
        assertThat(num(r3, "$.loan.damagedQuantity")).isEqualTo(1);
        assertThat(num(r3, "$.item.totalQuantity")).isEqualTo(8);
        assertThat(num(r3, "$.item.outQuantity")).isZero();
        assertThat(code(takeBack(org.owner(), org, id, loan, 1, "SAGLAM"), 409)).isEqualTo("EQUIPMENT_LOAN_ALREADY_RETURNED");
    }

    @Test
    void takeBackChecksTheLoanTheShapeAndTheDay() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String other = create(org.owner(), org, "Top", 10);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String loan = read(ok(giveCall(org.owner(), org, id, give(true, share(ece, 2))), 201), "$.loans[0].id");

        // the loan of another item, an unknown loan
        assertThat(code(takeBack(org.owner(), org, other, loan, 1, "SAGLAM"), 404)).isEqualTo("EQUIPMENT_LOAN_NOT_FOUND");
        assertThat(code(takeBack(org.owner(), org, id, java.util.UUID.randomUUID().toString(), 1, "SAGLAM"), 404)).isEqualTo("EQUIPMENT_LOAN_NOT_FOUND");
        assertThat(code(takeBack(org.owner(), org, id, loan, 0, "SAGLAM"), 400)).isEqualTo("VALIDATION_FAILED");
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/loans/" + loan + "/return", Map.of("quantity", 1, "condition", "OK")), 400))
                .isEqualTo("INVALID_REQUEST");
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + id + "/loans/" + loan + "/return", Map.of("quantity", 1, "condition", "SAGLAM",
                "returnedOn", daysFromToday(3))), 400)).isEqualTo("EQUIPMENT_DATE_INVALID");
        assertThat(out(org, id)).isEqualTo(2);
    }

    // ---------------------------------------------------------------- lists

    @Test
    void theListsOfLoansOverdueReturnsAndAStudentsEquipmentAndTheHistory() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 20);
        String top = create(org.owner(), org, "Top", 20);
        String ece = student(org.owner(), org, "Ece", "Yilmaz");
        String ali = student(org.owner(), org, "Ali", "Demir");

        Map<String, Object> late = give(true, share(ece, 2));
        late.put("givenOn", daysFromToday(-10));
        late.put("expectedBackOn", daysFromToday(-3));
        String lateLoan = read(ok(giveCall(org.owner(), org, id, late), 201), "$.loans[0].id");
        Map<String, Object> onTime = give(true, share(ali, 1));
        onTime.put("givenOn", daysFromToday(-2));
        onTime.put("expectedBackOn", daysFromToday(5));
        ok(giveCall(org.owner(), org, id, onTime), 201);
        ok(giveCall(org.owner(), org, top, give(false, share(ece, 1))), 201);
        Map<String, Object> noDate = give(true, share(ece, 4));
        noDate.put("givenOn", daysFromToday(-30));
        ok(giveCall(org.owner(), org, top, noDate), 201);

        // overdue: only the open loan whose day has passed
        String overdue = ok(call(org.staff(), "GET", base(org) + "/overdue", null), 200);
        assertThat(list(overdue, "$.items[*].id")).containsExactly(lateLoan);
        assertThat(JsonPath.<Boolean>read(overdue, "$.items[0].overdue")).isTrue();
        assertThat(read(overdue, "$.items[0].firstName")).isEqualTo("Ece");
        ok(takeBack(org.owner(), org, id, lateLoan, 2, "SAGLAM"), 200);
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/overdue", null), 200), "$.items")).isEmpty();

        // the loans of the whole kurum: who holds what (default: held now)
        String all = ok(call(org.staff(), "GET", base(org) + "/loans", null), 200);
        assertThat(list(all, "$.items[*].status")).isNotEmpty().allMatch("OPEN"::equals);
        assertThat(list(all, "$.items[*].firstName")).containsExactlyInAnyOrder("Ali", "Ece");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/loans?sort=STUDENT_DESC", null), 200), "$.items[*].firstName")).containsExactly("Ece", "Ali");
        assertThat(read(ok(call(org.owner(), "GET", base(org) + "/loans?sort=GIVEN_ASC", null), 200), "$.items[0].firstName")).isEqualTo("Ece");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/loans?q=TOP", null), 200), "$.items[*].firstName")).containsExactly("Ece");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/loans?q=ali", null), 200), "$.items[*].firstName")).containsExactly("Ali");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/loans?itemId=" + id, null), 200), "$.items[*].firstName")).containsExactly("Ali");
        assertThat(num(ok(call(org.owner(), "GET", base(org) + "/loans?status=ALL&sort=EXPECTED_ASC", null), 200), "$.totalElements")).isGreaterThan(2);
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/loans?overdueOnly=true", null), 200), "$.items")).isEmpty();
        for (com.kursbul.api.dto.equipment.EquipmentLoanSort s : com.kursbul.api.dto.equipment.EquipmentLoanSort.values()) {
            ok(call(org.owner(), "GET", base(org) + "/loans?sort=" + s, null), 200);
        }
        assertThat(code(call(org.owner(), "GET", base(org) + "/loans?sort=NOPE", null), 400)).isEqualTo("INVALID_REQUEST");
        assertThat(code(call(org.owner(), "GET", base(org) + "/loans?itemId=" + java.util.UUID.randomUUID(), null), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");

        // the loans of an item by status
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/" + id + "/loans?status=OPEN", null), 200), "$.items[*].firstName")).containsExactly("Ali");
        assertThat(list(ok(call(org.owner(), "GET", base(org) + "/" + id + "/loans?status=CLOSED", null), 200), "$.items[*].firstName")).containsExactly("Ece");
        assertThat(num(ok(call(org.owner(), "GET", base(org) + "/" + id + "/loans", null), 200), "$.totalElements")).isEqualTo(2);
        assertThat(code(call(org.owner(), "GET", base(org) + "/" + id + "/loans?status=NOPE", null), 400)).isEqualTo("INVALID_REQUEST");

        // a student's equipment: held now and before
        String url = "/api/v1/providers/" + org.providerId() + "/students/" + ece + "/equipment";
        String held = ok(call(org.staff(), "GET", url + "?status=OPEN", null), 200);
        assertThat(list(held, "$.loans.items[*].itemName")).containsExactly("Top");
        assertThat(num(held, "$.heldNowQuantity")).isEqualTo(4);
        String before = ok(call(org.owner(), "GET", url + "?status=CLOSED", null), 200);
        assertThat(list(before, "$.loans.items[*].status")).containsExactlyInAnyOrder("GIVEN_AWAY", "RETURNED");
        assertThat(num(ok(call(org.owner(), "GET", url, null), 200), "$.loans.totalElements")).isEqualTo(3);
        Org other = org();
        assertThat(code(call(other.owner(), "GET", "/api/v1/providers/" + other.providerId() + "/students/" + ece + "/equipment", null), 404))
                .isEqualTo("STUDENT_NOT_FOUND");

        // the history of an item: loans and adjustments, newest first
        String history = ok(call(org.owner(), "GET", base(org) + "/" + id + "/history", null), 200);
        assertThat(num(history, "$.totalElements")).isEqualTo(3); // 1 purchase + 2 loans
        assertThat(list(history, "$.items[*].type")).containsExactlyInAnyOrder("ADJUSTMENT", "LOAN", "LOAN");
        assertThat(list(history, "$.items[?(@.type=='ADJUSTMENT')].reason")).containsExactly("PURCHASED");
        assertThat(list(history, "$.items[?(@.type=='LOAN')].firstName")).containsExactlyInAnyOrder("Ece", "Ali");
        String page2 = ok(call(org.owner(), "GET", base(org) + "/" + id + "/history?page=1&size=2", null), 200);
        assertThat(list(page2, "$.items")).hasSize(1);
        assertThat(code(call(org.owner(), "GET", base(org) + "/" + id + "/history?page=200&size=100", null), 400)).isEqualTo("INVALID_PAGE");
    }

    // ---------------------------------------------------------------- access and the log

    @Test
    void staffMayDoEverythingAnOutsiderAnAdminAndAnAnonymousCallerMayNot() throws Exception {
        Org org = org();
        Org other = org();
        Login admin = admin();
        String id = create(org.staff(), org, "Forma", 5);
        String s = student(org.staff(), org, "Ece", "Yilmaz");
        ok(giveCall(org.staff(), org, id, give(true, share(s, 1))), 201);

        for (Login outsider : List.of(other.owner(), other.staff(), admin)) {
            assertThat(code(call(outsider, "GET", base(org), null), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(outsider, "GET", base(org) + "/" + id, null), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(call(outsider, "POST", base(org), item("Hack", 1)), 403)).isEqualTo("FORBIDDEN");
            assertThat(code(giveCall(outsider, org, id, give(true, share(s, 1))), 403)).isEqualTo("FORBIDDEN");
        }
        assertThat(code(call(null, "GET", base(org), null), 401)).isEqualTo("UNAUTHENTICATED");
        // an item of another kurum under my own provider id
        String foreign = create(other.owner(), other, "Yabancı", 3);
        assertThat(code(call(org.owner(), "GET", base(org) + "/" + foreign, null), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");
        assertThat(code(call(org.owner(), "POST", base(org) + "/" + foreign + "/increase", Map.of("quantity", 1)), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");
        assertThat(code(call(org.owner(), "DELETE", base(org) + "/" + foreign, null), 404)).isEqualTo("EQUIPMENT_NOT_FOUND");
        assertThat(total(other, foreign)).isEqualTo(3);
    }

    @Test
    void theActivityLogHoldsIdsAndNumbersButNeverAnItemNameAStudentNameOrANote() throws Exception {
        Org org = org();
        String id = ok(call(org.owner(), "POST", base(org), Map.of("name", "GizliMalzemeAdı", "quantity", 10, "note", "GizliNotMetni")), 201);
        id = read(id, "$.id");
        String s = student(org.owner(), org, "Gizlisim", "Gizlisoyad");
        Map<String, Object> g = give(true, share(s, 2));
        g.put("note", "VerilişNotuGizli");
        String loan = read(ok(giveCall(org.owner(), org, id, g), 201), "$.loans[0].id");
        ok(takeBack(org.owner(), org, id, loan, 1, "KAYIP"), 200);
        ok(call(org.owner(), "POST", base(org) + "/" + id + "/increase", Map.of("quantity", 5, "note", "ArtışNotuGizli")), 200);
        ok(call(org.owner(), "POST", base(org) + "/" + id + "/adjustments", Map.of("delta", -1, "reason", "LOST", "note", "KayıpNotuGizli")), 200);
        int v = num(get(org.owner(), org, id), "$.version");
        ok(call(org.owner(), "PUT", base(org) + "/" + id, Map.of("version", v, "name", "YeniGizliAd", "note", "YeniNotGizli")), 200);
        String other = create(org.owner(), org, "Silinecek", 1);
        ok(call(org.owner(), "DELETE", base(org) + "/" + other, null), 204);

        assertThat(actions(org.providerId())).contains("EQUIPMENT_CREATED", "EQUIPMENT_GIVEN", "EQUIPMENT_RETURNED", "EQUIPMENT_QUANTITY_INCREASED",
                "EQUIPMENT_ADJUSTED", "EQUIPMENT_UPDATED", "EQUIPMENT_DELETED");
        String all = String.join("|", jdbc.queryForList("select action || ' ' || coalesce(details::text, '') from activity_log where provider_id = ?::uuid",
                String.class, org.providerId()));
        assertThat(all).doesNotContain("Gizli").doesNotContain("gizli").doesNotContain("YeniGizliAd");
        assertThat(all).contains("\"fields\"").contains("\"loanCount\"").contains("KAYIP");
    }

    // ---------------------------------------------------------------- cascades and "download my data"

    @Test
    void deletingAStudentWithEquipmentOutIsRefusedAndOtherwiseTheLoansGoWithTheStudent() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String holder = student(org.owner(), org, "Hol", "Der");
        String clean = student(org.owner(), org, "Cle", "An");
        String studentsUrl = "/api/v1/providers/" + org.providerId() + "/students/";
        String loan = read(ok(giveCall(org.owner(), org, id, give(true, share(holder, 2))), 201), "$.loans[0].id");
        ok(giveCall(org.owner(), org, id, give(false, share(clean, 1))), 201);
        ok(giveCall(org.owner(), org, id, give(true, share(clean, 1))), 201);

        assertThat(code(call(org.owner(), "DELETE", studentsUrl + holder, null), 409)).isEqualTo("STUDENT_HAS_EQUIPMENT_OUT");
        assertThat(code(call(org.owner(), "DELETE", studentsUrl + clean, null), 409)).isEqualTo("STUDENT_HAS_EQUIPMENT_OUT"); // one returnable loan is still out
        String cleanLoan = jdbc.queryForObject("select id::text from equipment_loan where student_id = ?::uuid and returnable", String.class, clean);
        ok(takeBack(org.owner(), org, id, cleanLoan, 1, "SAGLAM"), 200);
        ok(call(org.owner(), "DELETE", studentsUrl + clean, null), 204);
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where student_id = ?::uuid", Integer.class, clean)).isZero();
        // the number stays explained: the GIVEN_AWAY adjustment is still there, without its loan
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment where item_id = ?::uuid and reason = 'GIVEN_AWAY' and loan_id is null", Integer.class, id))
                .isEqualTo(1);
        assertThat(total(org, id)).isEqualTo(9);
        assertThat(jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'STUDENT_DELETED'", String.class, org.providerId()))
                .contains("\"equipmentLoans\"");
        // the holder's loan is untouched
        assertThat(out(org, id)).isEqualTo(2);
        ok(takeBack(org.owner(), org, id, loan, 2, "SAGLAM"), 200);
    }

    @Test
    void deletingTheProviderDeletesItsEquipment() throws Exception {
        Org org = org();
        String id = create(org.owner(), org, "Forma", 10);
        String s = student(org.owner(), org, "Ece", "Yilmaz");
        ok(giveCall(org.owner(), org, id, give(true, share(s, 2))), 201);
        jdbc.update("delete from provider where id = ?::uuid", org.providerId());
        assertThat(jdbc.queryForObject("select count(*) from equipment_item where id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from equipment_loan where item_id = ?::uuid", Integer.class, id)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from equipment_adjustment where item_id = ?::uuid", Integer.class, id)).isZero();
    }

    @Test
    void downloadMyDataHoldsTheLinkedStudentsEquipmentWithoutTheKurumsNote() throws Exception {
        Org org = org();
        String course = course(org, "SPORTS", null);
        Login user = plainUser();
        String app = applicationId(submit(user, childBody(course, "Linked", "Child")));
        act(org.owner(), org, app, "accept");
        String studentId = read(ok(call(org.owner(), "GET", "/api/v1/providers/" + org.providerId() + "/students", null), 200), "$.items[0].id");
        String id = create(org.owner(), org, "Mavi forma", 10);
        Map<String, Object> g = give(true, share(studentId, 3));
        g.put("note", "KurumunOzelNotu");
        g.put("expectedBackOn", daysFromToday(20));
        String loan = read(ok(giveCall(org.owner(), org, id, g), 201), "$.loans[0].id");
        ok(takeBack(org.owner(), org, id, loan, 1, "HASARLI"), 200);
        ok(giveCall(org.owner(), org, id, give(false, share(studentId, 2))), 201);

        String export = ok(call(user, "GET", "/api/v1/accounts/" + user.accountId() + "/data-export", null), 200);
        assertThat(JsonPath.<Integer>read(export, "$.linkedStudents[0].equipment.length()")).isEqualTo(2);
        assertThat(read(export, "$.linkedStudents[0].equipment[0].itemName")).isEqualTo("Mavi forma");
        assertThat(num(export, "$.linkedStudents[0].equipment[0].quantity")).isEqualTo(3);
        assertThat(num(export, "$.linkedStudents[0].equipment[0].returnedQuantity")).isEqualTo(1);
        assertThat(num(export, "$.linkedStudents[0].equipment[0].damagedQuantity")).isEqualTo(1);
        assertThat(read(export, "$.linkedStudents[0].equipment[0].returnCondition")).isEqualTo("HASARLI");
        assertThat(JsonPath.<Boolean>read(export, "$.linkedStudents[0].equipment[1].returnable")).isFalse();
        assertThat(export).doesNotContain("KurumunOzelNotu");
        // somebody else's data download holds none of it
        Login stranger = plainUser();
        assertThat(ok(call(stranger, "GET", "/api/v1/accounts/" + stranger.accountId() + "/data-export", null), 200)).doesNotContain("Mavi forma");
    }

    // ---------------------------------------------------------------- the Excel export

    @Test
    void theExportOpensOnTheStockWhenNobodyHoldsAnything() throws Exception {
        Org org = org();
        create(org.owner(), org, "Mavi forma", 10);
        create(org.owner(), org, "Voleybol topu", 5);
        try (Workbook wb = book(call(org.owner(), "GET", base(org) + "/export?acknowledgeKvkk=true", null).getResponse().getContentAsByteArray())) {
            assertThat(wb.getSheetName(0)).isEqualTo("Stok");
            assertThat(texts(wb.getSheetAt(0).getRow(1))).startsWith("Mavi forma", "10", "0", "10");
            assertThat(wb.getSheetAt(0).getLastRowNum()).isEqualTo(2);
            assertThat(texts(wb.getSheet("Kimde ne var").getRow(1)).get(0)).isEqualTo("Kayıt yok.");
            WorkbookAssertions.plainTables(wb, "Stok", "Kimde ne var", "Geciken iadeler");
        }
    }

    @Test
    void theExportListsWhoHoldsWhatAndTheStockWithTheKvkkFlagAndTheFormulaGuard() throws Exception {
        Org org = org();
        String bag = create(org.owner(), org, "Antrenman çantası", 50);
        String evil = create(org.owner(), org, "=HYPERLINK(\"http://x\")", 5);
        String s1 = student(org.owner(), org, "Ece", "Yilmaz");
        String s2 = student(org.owner(), org, "Cem", "Kötü");
        Map<String, Object> late = give(true, share(s1, 2));
        late.put("givenOn", daysFromToday(-10));
        late.put("expectedBackOn", daysFromToday(-1));
        late.put("note", "+Not");
        ok(giveCall(org.owner(), org, bag, late), 201);
        ok(giveCall(org.owner(), org, bag, give(true, share(s2, 3))), 201);
        ok(giveCall(org.owner(), org, evil, give(false, share(s1, 1))), 201); // given for good: not in "who holds what"

        // the KVKK flag is required (and checked before anything is read)
        assertThat(code(call(org.owner(), "GET", base(org) + "/export", null), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");
        assertThat(code(call(org.owner(), "GET", base(org) + "/export?acknowledgeKvkk=false", null), 400)).isEqualTo("KVKK_ACKNOWLEDGEMENT_REQUIRED");

        MvcResult res = call(org.staff(), "GET", base(org) + "/export?acknowledgeKvkk=true", null);
        MockHttpServletResponse r = res.getResponse();
        assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo(XLSX);
        assertThat(r.getHeader("Cache-Control")).contains("no-store");
        assertThat(r.getHeader("Content-Disposition")).startsWith("attachment").containsPattern("\"malzeme-\\d{2}-\\d{2}-\\d{4}\\.xlsx\"");

        try (Workbook wb = book(r.getContentAsByteArray())) {
            Sheet held = wb.getSheet("Kimde ne var");
            assertThat(texts(held.getRow(0))).containsExactly("Malzeme tipi", "Öğrenci", "Adet", "Veriliş tarihi", "Beklenen iade tarihi", "Gecikti", "Not");
            assertThat(held.getLastRowNum()).isEqualTo(2);
            // by name key, then student name: both loans are of the bag
            List<String> first = texts(held.getRow(1));
            assertThat(first.get(0)).isEqualTo("Antrenman çantası");
            assertThat(first.get(1)).isEqualTo("Cem Kötü");
            assertThat(first.get(2)).isEqualTo("3");
            assertThat(first.get(5)).isEqualTo("Hayır");
            List<String> second = texts(held.getRow(2));
            assertThat(second.get(1)).isEqualTo("Ece Yilmaz");
            assertThat(second.get(2)).isEqualTo("2");
            assertThat(second.get(5)).isEqualTo("Evet");
            assertThat(second.get(6)).isEqualTo("'+Not");
            assertThat(held.getRow(2).getCell(2).getCellType()).isEqualTo(CellType.NUMERIC);

            Sheet stock = wb.getSheet("Stok");
            assertThat(texts(stock.getRow(0))).containsExactly("Malzeme tipi", "Toplam", "Öğrencilerde", "Depoda", "Not", "Kullanım oranı");
            assertThat(stock.getLastRowNum()).isEqualTo(2);
            // the order follows the database collation, so look the rows up by name
            Map<String, List<String>> byName = new LinkedHashMap<>();
            for (int i = 1; i <= stock.getLastRowNum(); i++) {
                List<String> cells = texts(stock.getRow(i));
                byName.put(cells.get(0), cells);
            }
            assertThat(byName.get("'=HYPERLINK(\"http://x\")")).startsWith("'=HYPERLINK(\"http://x\")", "4", "0", "4");
            assertThat(byName.get("Antrenman çantası")).startsWith("Antrenman çantası", "50", "5", "45");
            assertThat(wb.getSheet("Bilgi")).isNotNull();
            Row numbers = wb.getSheet("Özet").getRow(4); // types, pieces, with students, in store, overdue
            for (int i = 0; i < 5; i++) {
                assertThat(numbers.getCell(i).getNumericCellValue()).isEqualTo(new double[] {2, 54, 5, 49, 2}[i]);
            }
            Sheet lateLoans = wb.getSheet("Geciken iadeler");
            assertThat(lateLoans.getLastRowNum()).isEqualTo(1);
            assertThat(texts(lateLoans.getRow(1)).subList(0, 3)).containsExactly("Ece Yilmaz", "Antrenman çantası", "2");
            WorkbookAssertions.onlyOwnFormulas(r.getContentAsByteArray());
            WorkbookAssertions.plainTables(wb, "Kimde ne var", "Stok", "Geciken iadeler");
        }
        assertThat(actions(org.providerId())).contains("EXPORT_EQUIPMENT");
        assertThat(jdbc.queryForObject("select details::text from activity_log where provider_id = ?::uuid and action = 'EXPORT_EQUIPMENT'", String.class,
                org.providerId())).doesNotContain("Ece").doesNotContain("Antrenman");
        // another kurum's owner cannot download this file
        Org other = org();
        assertThat(code(call(other.owner(), "GET", base(org) + "/export?acknowledgeKvkk=true", null), 403)).isEqualTo("FORBIDDEN");
    }
}
