package com.kursbul.api.util.export;

import static org.assertj.core.api.Assertions.assertThat;

import com.kursbul.api.util.export.XlsxCalc.When;
import com.kursbul.api.util.export.XlsxFormula.Ref;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxSummary.Card;
import java.io.ByteArrayInputStream;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** The summary page: what a filter box does, with names that a spreadsheet could misread. */
class XlsxBookTest {

    private static final List<String> NAMES = List.of("Yüzme *", "Yüzme", "yüzme", "<5 yaş, \"mini\" grup", "=1+1", "Dans ~?");

    @Test
    void everyChoiceOfAFilterBoxCountsItsOwnRowsOnly() throws Exception {
        byte[] file;
        List<String> labels = XlsxCalc.labels("Tüm kurslar", NAMES);
        assertThat(labels).containsExactly("Yüzme *", "Yüzme", "yüzme (2)", "<5 yaş, \"mini\" grup", "'=1+1", "Dans ~?");
        try (XlsxBook book = new XlsxBook()) {
            XlsxSummary page = book.summary(20, 20, 20).banner("Başlık", "Alt başlık");
            XlsxCalc calc = book.calc(2, 1);
            for (int c = 1; c <= NAMES.size(); c++) {
                calc.add(0, Math.pow(10, c - 1), c, 1);
                calc.add(0, Math.pow(10, c - 1), c, 2);
            }
            calc.write();
            When course = page.filter(calc, 0, "Kurs seçin", "Tüm kurslar", labels);
            When month = page.filter(calc, 1, "Ay seçin", "Tüm aylar", List.of("Kasım 2026", "Aralık 2026"));
            int numbers = page.next() + 1;
            page.cards(new Card("Toplam", calc.sum(0, course, month), Format.INT), new Card("Pay", XlsxFormula.share(new Ref(numbers, 0), new Ref(numbers, 0)), Format.PERCENT));
            file = book.bytes();
        }
        WorkbookAssertions.onlyOwnFormulas(file);
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            var page = wb.getSheet("Özet");
            var total = page.getRow(6).getCell(0);
            assertThat(total.getNumericCellValue()).isEqualTo(222_222); // stored next to the formula
            assertThat(wb.isSheetHidden(wb.getSheetIndex("Hesap"))).isTrue();
            assertThat(page.getDataValidations()).hasSize(2);
            for (int c = 0; c < labels.size(); c++) {
                page.getRow(3).getCell(1).setCellValue(labels.get(c));
                page.getRow(4).getCell(1).setCellValue("Tüm aylar");
                assertThat(wb.getCreationHelper().createFormulaEvaluator().evaluate(total).getNumberValue()).as(labels.get(c)).isEqualTo(2 * Math.pow(10, c));
                page.getRow(4).getCell(1).setCellValue("Aralık 2026");
                assertThat(wb.getCreationHelper().createFormulaEvaluator().evaluate(total).getNumberValue()).as(labels.get(c)).isEqualTo(Math.pow(10, c));
            }
        }
    }

    @Test
    void aBoxWithOneChoiceIsLeftOut() {
        try (XlsxBook book = new XlsxBook()) {
            XlsxSummary page = book.summary(20, 20);
            assertThat(page.filter(book.calc(1, 1).write(), 0, "Kurs seçin", "Tüm kurslar", List.of("Yüzme"))).isNull();
        }
    }
}
