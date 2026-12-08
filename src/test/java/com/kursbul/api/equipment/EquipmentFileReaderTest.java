package com.kursbul.api.equipment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.equipment.CsvReader;
import com.kursbul.api.util.equipment.EquipmentFileReader;
import com.kursbul.api.util.equipment.EquipmentFileReader.RawRow;
import com.kursbul.api.util.equipment.XlsxSheetReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/**
 * The upload readers (doc 34 section 5), without a Spring context: CSV (separators, quotes, byte order mark, code page), xlsx through the SAX reader
 * (built here with POI, nothing committed), the type and size checks, the row limit and the zip-bomb guard.
 */
class EquipmentFileReaderTest {

    private static final long NO_SIZE = 0;

    private static byte[] csv(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static List<RawRow> readCsv(String text) {
        byte[] b = csv(text);
        return EquipmentFileReader.read("malzeme.csv", b.length, b);
    }

    private static byte[] xlsx(Object[]... rows) throws IOException {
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
                    } else if (v instanceof Boolean b) {
                        row.createCell(c).setCellValue(b);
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

    private static List<RawRow> readXlsx(byte[] bytes) {
        return EquipmentFileReader.read("malzeme.xlsx", bytes.length, bytes);
    }

    private static String code(Runnable r) {
        try {
            r.run();
        } catch (ApiException e) {
            return e.getCode();
        }
        return null;
    }

    // ---------------------------------------------------------------- CSV

    @Test
    void semicolonAndCommaSeparatedFilesAreRead() {
        List<RawRow> semi = readCsv("Malzeme tipi;Adet;Not\r\nForma;30;Kırmızı\r\nTop;12;\r\n");
        assertThat(semi).extracting(RawRow::name).containsExactly("Forma", "Top");
        assertThat(semi).extracting(RawRow::quantity).containsExactly("30", "12");
        assertThat(semi.get(0).note()).isEqualTo("Kırmızı");

        List<RawRow> comma = readCsv("Malzeme tipi,Adet,Not\nForma,30,Kırmızı\nTop,12,\n");
        assertThat(comma).extracting(RawRow::name).containsExactly("Forma", "Top");
        assertThat(comma).extracting(RawRow::quantity).containsExactly("30", "12");
    }

    @Test
    void aTabSeparatedFileAndAnExcelSepLineAreRead() {
        assertThat(readCsv("Malzeme tipi\tAdet\nForma\t5\n")).extracting(RawRow::quantity).containsExactly("5");
        assertThat(readCsv("sep=;\r\nMalzeme tipi;Adet\r\nForma;5\r\n")).extracting(RawRow::name).containsExactly("Forma");
    }

    @Test
    void aUtf8ByteOrderMarkIsDropped() {
        List<RawRow> rows = readCsv("\uFEFFMalzeme tipi;Adet\r\nForma;5\r\n");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).name()).isEqualTo("Forma");
    }

    @Test
    void quotedFieldsKeepSeparatorsQuotesAndLineBreaks() {
        List<RawRow> rows = readCsv("Malzeme tipi;Adet;Not\r\n\"Forma; kırmızı\";5;\"He said \"\"hi\"\"\"\r\n\"İki\r\nsatır\";3;\"a,b\"\r\n");
        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).name()).isEqualTo("Forma; kırmızı");
        assertThat(rows.get(0).note()).isEqualTo("He said \"hi\"");
        assertThat(rows.get(1).name()).isEqualTo("İki\r\nsatır");
        assertThat(rows.get(1).note()).isEqualTo("a,b");
        // line numbers are record numbers (a quoted line break is one record): heading = 1
        assertThat(rows).extracting(RawRow::line).containsExactly(2, 3);
    }

    @Test
    void aQuoteInsideAnUnquotedFieldIsAnOrdinaryCharacterAndBlankLinesAreSkipped() {
        List<RawRow> rows = readCsv("Malzeme tipi;Adet\n\nTop 5\" boy;4\n   ;  \nKale;1");
        assertThat(rows).extracting(RawRow::name).containsExactly("Top 5\" boy", "Kale");
        assertThat(rows).extracting(RawRow::line).containsExactly(3, 5);
    }

    @Test
    void anUnclosedQuoteIsUnreadable() {
        assertThat(code(() -> readCsv("Malzeme tipi;Adet\n\"Forma;5\n"))).isEqualTo("EQUIPMENT_FILE_UNREADABLE");
    }

    @Test
    void aFileThatIsNotUtf8IsReadAsTheTurkishWindowsCodePage() {
        byte[] b = "Malzeme tipi;Adet\r\nÇanta;5\r\n".getBytes(Charset.forName("windows-1254"));
        List<RawRow> rows = EquipmentFileReader.read("malzeme.csv", b.length, b);
        assertThat(rows.get(0).name()).isEqualTo("Çanta");
    }

    @Test
    void headingsAreFoundInAnyOrderInTurkishOrEnglishAndTheNoteIsOptional() {
        assertThat(readCsv("Adet;Malzeme tipi\n5;Forma\n")).extracting(RawRow::name).containsExactly("Forma");
        List<RawRow> en = readCsv("Item type,Quantity,Note\nBag,2,black\n");
        assertThat(en.get(0).name()).isEqualTo("Bag");
        assertThat(en.get(0).note()).isEqualTo("black");
        assertThat(readCsv("MALZEME TIPI;ADET\nForma;5\n")).hasSize(1);
        assertThat(readCsv("Malzeme tipi;Adet\nForma;5\n").get(0).note()).isNull();
    }

    @Test
    void wrongHeadingsEmptyFilesAndHeadingOnlyFilesAreRefusedWithACode() {
        assertThat(code(() -> readCsv("Ad;Sayı\nForma;5\n"))).isEqualTo("EQUIPMENT_HEADINGS_INVALID");
        assertThat(code(() -> readCsv("Malzeme tipi;Not\nForma;x\n"))).isEqualTo("EQUIPMENT_HEADINGS_INVALID"); // no quantity column
        assertThat(code(() -> readCsv("Forma;5\nTop;4\n"))).isEqualTo("EQUIPMENT_HEADINGS_INVALID"); // a file without a heading row
        assertThat(code(() -> readCsv(""))).isEqualTo("EQUIPMENT_FILE_EMPTY");
        assertThat(code(() -> readCsv("\r\n\r\n  \r\n"))).isEqualTo("EQUIPMENT_FILE_EMPTY");
        assertThat(code(() -> readCsv("Malzeme tipi;Adet\r\n"))).isEqualTo("EQUIPMENT_FILE_EMPTY");
    }

    @Test
    void atMost500DataRowsAreAccepted() {
        StringBuilder ok = new StringBuilder("Malzeme tipi;Adet\n");
        for (int i = 1; i <= 500; i++) {
            ok.append("Tip ").append(i).append(";1\n");
        }
        assertThat(readCsv(ok.toString())).hasSize(500);
        assertThat(code(() -> readCsv(ok + "Tip 501;1\n"))).isEqualTo("EQUIPMENT_TOO_MANY_ROWS");
    }

    @Test
    void sizeTypeAndContentAreCheckedBeforeParsing() {
        byte[] big = new byte[1024 * 1024 + 1];
        assertThat(code(() -> EquipmentFileReader.read("a.csv", big.length, big))).isEqualTo("EQUIPMENT_FILE_TOO_LARGE");
        // the size the container reported counts even when the array is small
        assertThat(code(() -> EquipmentFileReader.read("a.csv", 5L * 1024 * 1024, new byte[10]))).isEqualTo("EQUIPMENT_FILE_TOO_LARGE");

        byte[] text = csv("Malzeme tipi;Adet\nForma;5\n");
        assertThat(code(() -> EquipmentFileReader.read("a.xls", text.length, text))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(() -> EquipmentFileReader.read("a.exe", text.length, text))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(() -> EquipmentFileReader.read("noextension", text.length, text))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        assertThat(code(() -> EquipmentFileReader.read(null, text.length, text))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        // a text file renamed .xlsx has no zip magic bytes
        assertThat(code(() -> EquipmentFileReader.read("a.xlsx", text.length, text))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        // a binary file renamed .csv
        byte[] binary = {0, 1, 2, 3, 0, 0, 5};
        assertThat(code(() -> EquipmentFileReader.read("a.csv", binary.length, binary))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        // a real workbook renamed .csv
        byte[] book = assertDoesNotThrowBytes();
        assertThat(code(() -> EquipmentFileReader.read("a.csv", book.length, book))).isEqualTo("EQUIPMENT_FILE_TYPE_INVALID");
        // an extension path is only an extension
        assertThat(readCsv("Malzeme tipi;Adet\nForma;5\n")).hasSize(1);
        assertThat(EquipmentFileReader.read("C:\\temp\\x.CSV", text.length, text)).hasSize(1);
    }

    private static byte[] assertDoesNotThrowBytes() {
        try {
            return xlsx(new Object[] {"Malzeme tipi", "Adet"}, new Object[] {"Forma", 5});
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------------------------------------------------------------- xlsx

    @Test
    void anXlsxIsReadThroughTheSaxReaderWithNumbersTextAndTheRowNumbers() throws Exception {
        byte[] file = xlsx(
                new Object[] {"Malzeme tipi", "Adet", "Not"},
                new Object[] {"Antrenman çantası", 50, "Siyah, logolu"},
                new Object[] {},
                new Object[] {"Krampon 38", 12.0, null},
                new Object[] {"Top", "7", null},
                new Object[] {"Yarım", 2.5, null},
                new Object[] {"Mantık", true, null});
        List<RawRow> rows = readXlsx(file);
        assertThat(rows).extracting(RawRow::name).containsExactly("Antrenman çantası", "Krampon 38", "Top", "Yarım", "Mantık");
        assertThat(rows).extracting(RawRow::quantity).containsExactly("50", "12", "7", "2.5", "TRUE");
        assertThat(rows.get(0).note()).isEqualTo("Siyah, logolu");
        // the empty third row is skipped, the numbers are Excel's row numbers
        assertThat(rows).extracting(RawRow::line).containsExactly(2, 4, 5, 6, 7);
    }

    @Test
    void onlyTheFirstSheetIsRead() throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            Sheet first = book.createSheet("Malzeme");
            first.createRow(0).createCell(0).setCellValue("Malzeme tipi");
            first.getRow(0).createCell(1).setCellValue("Adet");
            first.createRow(1).createCell(0).setCellValue("Forma");
            first.getRow(1).createCell(1).setCellValue(3);
            Sheet second = book.createSheet("Açıklama");
            second.createRow(0).createCell(0).setCellValue("Gizli");
            second.getRow(0).createCell(1).setCellValue(99);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            List<RawRow> rows = readXlsx(out.toByteArray());
            assertThat(rows).extracting(RawRow::name).containsExactly("Forma");
        }
    }

    @Test
    void aFormulaIsNeverEvaluatedOnlyItsCachedValueIsRead() throws Exception {
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            Sheet sheet = book.createSheet("Malzeme");
            Row head = sheet.createRow(0);
            head.createCell(0).setCellValue("Malzeme tipi");
            head.createCell(1).setCellValue("Adet");
            Row cached = sheet.createRow(1);
            cached.createCell(0).setCellValue("Hesaplı");
            cached.createCell(1).setCellFormula("40+10");
            Row uncached = sheet.createRow(2);
            uncached.createCell(0).setCellValue("Hesapsız");
            uncached.createCell(1).setCellFormula("40+20");
            // Only the first formula gets a cached value (POI evaluates it); the second has none.
            book.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(cached.getCell(1));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            List<RawRow> rows = readXlsx(out.toByteArray());
            assertThat(rows).extracting(RawRow::name).containsExactly("Hesaplı", "Hesapsız");
            assertThat(rows.get(0).quantity()).isEqualTo("50"); // the cached value
            assertThat(rows.get(1).quantity()).isNullOrEmpty(); // never calculated here
        }
    }

    @Test
    void moreThan500RowsInAnXlsxAreRefused() throws Exception {
        List<Object[]> rows = new ArrayList<>();
        rows.add(new Object[] {"Malzeme tipi", "Adet"});
        for (int i = 1; i <= 501; i++) {
            rows.add(new Object[] {"Tip " + i, 1});
        }
        assertThat(code(() -> {
            try {
                readXlsx(xlsx(rows.toArray(new Object[0][])));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        })).isEqualTo("EQUIPMENT_TOO_MANY_ROWS");
    }

    @Test
    void aZipThatIsNoWorkbookIsUnreadable() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("hello.txt"));
            zip.write("hello".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        byte[] bytes = out.toByteArray();
        assertThat(code(() -> EquipmentFileReader.read("a.xlsx", bytes.length, bytes))).isEqualTo("EQUIPMENT_FILE_UNREADABLE");
        // and a zip that starts like one but is cut off
        byte[] cut = {'P', 'K', 3, 4, 1, 2, 3};
        assertThat(code(() -> EquipmentFileReader.read("a.xlsx", cut.length, cut))).isEqualTo("EQUIPMENT_FILE_UNREADABLE");
    }

    @Test
    void aWorkbookWhoseSheetInflatesFarTooMuchIsRefusedByTheZipGuard() throws Exception {
        byte[] good = xlsx(new Object[] {"Malzeme tipi", "Adet"}, new Object[] {"Forma", 5});
        // Rebuild the package with a worksheet of 20 MB of spaces: tiny when packed, huge when unpacked (ratio and entry size far past the limits).
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(good)); ZipOutputStream zip = new ZipOutputStream(out)) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                zip.putNextEntry(new ZipEntry(e.getName()));
                if (e.getName().equals("xl/worksheets/sheet1.xml")) {
                    zip.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>".getBytes(StandardCharsets.UTF_8));
                    byte[] spaces = new byte[1024 * 1024];
                    java.util.Arrays.fill(spaces, (byte) ' ');
                    for (int i = 0; i < 20; i++) {
                        zip.write(spaces);
                    }
                    zip.write("</sheetData></worksheet>".getBytes(StandardCharsets.UTF_8));
                } else {
                    in.transferTo(zip);
                }
                zip.closeEntry();
            }
        }
        byte[] bomb = out.toByteArray();
        assertThat(bomb.length).isLessThan(1024 * 1024); // it passes the 1 MB size check, only the zip guard stops it
        assertThat(code(() -> EquipmentFileReader.read("a.xlsx", bomb.length, bomb))).isEqualTo("EQUIPMENT_FILE_UNREADABLE");
        assertThatThrownBy(() -> XlsxSheetReader.read(bomb, 501)).isInstanceOf(XlsxSheetReader.UnreadableWorkbookException.class);
    }

    @Test
    void theCsvReaderStopsAfterTheRowLimit() {
        StringBuilder sb = new StringBuilder("a;b\n");
        for (int i = 0; i < 20; i++) {
            sb.append("x;").append(i).append('\n');
        }
        CsvReader.Result result = CsvReader.read(sb.toString(), 5);
        assertThat(result.rows()).hasSize(5);
        assertThat(result.truncated()).isTrue();
        assertThat(NO_SIZE).isZero();
    }
}
