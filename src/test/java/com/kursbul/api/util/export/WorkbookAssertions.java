package com.kursbul.api.util.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** The formula-injection rule of the Excel exports (doc 24 section 4). */
public final class WorkbookAssertions {

    /** Cell addresses, numbers and four functions: no text from a user fits in here. */
    private static final Pattern OWN = Pattern.compile("(?:SUMIFS|SUMPRODUCT|SUM|IF|'?Özet'?!|Hesap!|\\$?[A-Z]{1,3}\\$?\\d+|\\d+|\">0\"|[(),:+*/=])+");
    private static final Pattern FORMULA = Pattern.compile("<f[^>]*>(.*?)</f>", Pattern.DOTALL);

    private WorkbookAssertions() {
    }

    /** No chart anywhere, the first list opens first, and each named sheet has filter buttons but is no Excel table (a phone's viewer showed those blank). */
    public static void plainTables(Workbook wb, String... lists) {
        XSSFWorkbook book = (XSSFWorkbook) wb;
        for (int i = 0; i < book.getNumberOfSheets(); i++) {
            var drawing = book.getSheetAt(i).getDrawingPatriarch();
            assertThat(drawing == null || drawing.getCharts().isEmpty()).as(book.getSheetName(i)).isTrue();
        }
        assertThat(book.getSheetName(book.getActiveSheetIndex())).isEqualTo(lists[0]);
        for (String name : lists) {
            assertThat(book.getSheet(name).getTables()).as(name).isEmpty();
            assertThat(book.getSheet(name).getCTWorksheet().isSetAutoFilter()).as(name).isTrue();
            assertThat(book.getSheet(name).getCTWorksheet().sizeOfConditionalFormattingArray()).as(name).isZero();
        }
    }

    /** Formulas are only on the pages "Özet" and "Hesap", are only our own ones, and none of them has an error as its result. */
    public static void onlyOwnFormulas(byte[] file) throws IOException {
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(file))) {
            for (Sheet sheet : wb) {
                for (Row row : sheet) {
                    for (Cell c : row) {
                        String at = sheet.getSheetName() + " " + c.getAddress();
                        if (c.getCellType() == CellType.FORMULA) {
                            assertThat(sheet.getSheetName()).as(at).isIn("Özet", "Hesap");
                            assertThat(c.getCellFormula()).as(at).matches(OWN);
                            assertThat(c.getCachedFormulaResultType()).as(at).isNotEqualTo(CellType.ERROR);
                        }
                    }
                }
            }
        }
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.getName().startsWith("xl/worksheets/sheet")) {
                    Matcher m = FORMULA.matcher(new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                    while (m.find()) {
                        assertThat(m.group(1).replace("&gt;", ">").replace("&quot;", "\"")).as(e.getName()).matches(OWN);
                    }
                }
            }
        }
    }
}
