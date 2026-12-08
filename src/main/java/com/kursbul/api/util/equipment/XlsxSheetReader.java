package com.kursbul.api.util.equipment;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.openxml4j.exceptions.OpenXML4JException;
import org.apache.poi.openxml4j.opc.OPCPackage;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.xssf.eventusermodel.ReadOnlySharedStringsTable;
import org.apache.poi.xssf.eventusermodel.XSSFReader;
import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Reads the first sheet of an {@code .xlsx} with the SAX (event) model, never with {@code XSSFWorkbook}: the sheet is read row by row and only the
 * rows that are kept stay in memory (production has a small heap, doc 34). What this class guarantees:
 * <ul>
 *   <li>POI's zip-bomb guards are set to strict values ({@link #configureZipLimits()}): a minimum inflate ratio and a maximum size per entry.</li>
 *   <li>Formulas are never evaluated: only the cached value ({@code <v>}) of a cell is read; a formula without a cached value is an empty cell.</li>
 *   <li>External links, other sheets, macros and everything else in the package are ignored: only the first sheet and the shared strings are opened.</li>
 *   <li>The XML reader is POI's hardened one (no DTDs, no external entities).</li>
 *   <li>The reading stops as soon as the row limit is passed.</li>
 * </ul>
 */
public final class XlsxSheetReader {

    /** The most columns read; a cell right of this is ignored. */
    private static final int MAX_COLUMNS = 30;
    /** The largest an unpacked part of the file may be (a sheet of 500 short rows is a few kilobytes; this stays far below the heap). */
    static final long MAX_ENTRY_SIZE = 8L * 1024 * 1024;
    /** The smallest allowed packed size to unpacked size ratio (POI's default is 0.01 as well: a part may not inflate more than 100 times). */
    static final double MIN_INFLATE_RATIO = 0.01d;
    static final long MAX_TEXT_SIZE = 2L * 1024 * 1024;
    static final long MAX_FILE_COUNT = 200;

    private XlsxSheetReader() {
    }

    /** The package could not be read as a spreadsheet (a broken zip, a zip bomb, a zip that is no workbook). */
    public static final class UnreadableWorkbookException extends Exception {
        public UnreadableWorkbookException(Throwable cause) {
            super("The workbook could not be read.", cause, false, false);
        }
    }

    /** Sets POI's global zip limits. Called before every read (cheap), so no other code can leave them loose. */
    static void configureZipLimits() {
        ZipSecureFile.setMinInflateRatio(MIN_INFLATE_RATIO);
        ZipSecureFile.setMaxEntrySize(MAX_ENTRY_SIZE);
        ZipSecureFile.setMaxTextSize(MAX_TEXT_SIZE);
        ZipSecureFile.setMaxFileCount(MAX_FILE_COUNT);
    }

    /** Reads the non-blank rows of the first sheet, at most {@code maxRows} of them (the heading row included). */
    public static CsvReader.Result read(byte[] bytes, int maxRows) throws UnreadableWorkbookException {
        configureZipLimits();
        try (OPCPackage pkg = OPCPackage.open(new ByteArrayInputStream(bytes))) {
            ReadOnlySharedStringsTable strings = new ReadOnlySharedStringsTable(pkg, false);
            XSSFReader reader = new XSSFReader(pkg);
            XSSFReader.SheetIterator sheets = (XSSFReader.SheetIterator) reader.getSheetsData();
            if (!sheets.hasNext()) {
                throw new UnreadableWorkbookException(null);
            }
            Handler handler = new Handler(strings, maxRows);
            try (InputStream first = sheets.next()) {
                XMLReader xml = XMLHelper.newXMLReader();
                xml.setContentHandler(handler);
                xml.parse(new InputSource(first));
            } catch (Handler.TooManyRows stop) {
                return new CsvReader.Result(handler.rows, true);
            }
            return new CsvReader.Result(handler.rows, false);
        } catch (UnreadableWorkbookException e) {
            throw e;
        } catch (IOException | OpenXML4JException | SAXException | RuntimeException | javax.xml.parsers.ParserConfigurationException e) {
            // A zip bomb, a broken package, a zip that is no workbook: one answer, the cause is not shown to the client.
            throw new UnreadableWorkbookException(e);
        }
    }

    /** The SAX handler of one worksheet part. */
    private static final class Handler extends DefaultHandler {

        /** Thrown to stop the parser when the row limit is passed. */
        static final class TooManyRows extends SAXException {
            TooManyRows() {
                super("Too many rows.");
            }
        }

        private final ReadOnlySharedStringsTable strings;
        private final int maxRows;
        final List<SheetRow> rows = new ArrayList<>();

        private int rowNumber;
        private List<String> cells;
        private int column;
        private String cellType;
        private final StringBuilder text = new StringBuilder();
        private boolean inValue;
        private boolean inInlineText;
        private int phoneticDepth;

        Handler(ReadOnlySharedStringsTable strings, int maxRows) {
            this.strings = strings;
            this.maxRows = maxRows;
        }

        @Override
        public void startElement(String uri, String localName, String qName, Attributes attributes) {
            String name = localName == null || localName.isEmpty() ? qName : localName;
            switch (name) {
                case "row" -> {
                    String r = attributes.getValue("r");
                    rowNumber = r != null && r.matches("[0-9]{1,7}") ? Integer.parseInt(r) : rowNumber + 1;
                    cells = new ArrayList<>();
                    column = 0;
                }
                case "c" -> {
                    String ref = attributes.getValue("r");
                    if (ref != null) {
                        column = columnOf(ref);
                    }
                    cellType = attributes.getValue("t");
                    text.setLength(0);
                }
                case "v" -> {
                    inValue = true;
                    text.setLength(0);
                }
                case "rPh" -> phoneticDepth++;
                case "t" -> {
                    if (phoneticDepth == 0 && "inlineStr".equals(cellType)) {
                        inInlineText = true;
                    }
                }
                default -> {
                    // <f> (the formula text) and everything else is ignored on purpose.
                }
            }
        }

        @Override
        public void characters(char[] ch, int start, int length) {
            if (inValue || inInlineText) {
                if (text.length() + length <= 40_000) {
                    text.append(ch, start, length);
                }
            }
        }

        @Override
        public void endElement(String uri, String localName, String qName) throws SAXException {
            String name = localName == null || localName.isEmpty() ? qName : localName;
            switch (name) {
                case "v" -> inValue = false;
                case "t" -> inInlineText = false;
                case "rPh" -> phoneticDepth--;
                case "c" -> {
                    if (column < MAX_COLUMNS && cells != null) {
                        while (cells.size() < column) {
                            cells.add("");
                        }
                        String value = valueOf();
                        if (cells.size() == column) {
                            cells.add(value);
                        }
                    }
                    column++;
                    cellType = null;
                    text.setLength(0);
                }
                case "row" -> endRow();
                default -> {
                }
            }
        }

        private void endRow() throws SAXException {
            List<String> done = cells;
            cells = null;
            if (done == null) {
                return;
            }
            boolean blank = true;
            for (String c : done) {
                if (!c.isBlank()) {
                    blank = false;
                    break;
                }
            }
            if (blank) {
                return;
            }
            if (rows.size() >= maxRows) {
                throw new TooManyRows();
            }
            rows.add(new SheetRow(rowNumber, List.copyOf(done)));
        }

        /** The text of the cell that just ended: only cached values, numbers in plain form ("50", not "5E1"). */
        private String valueOf() {
            String raw = text.toString();
            if (cellType == null || "n".equals(cellType)) {
                return plainNumber(raw);
            }
            switch (cellType) {
                case "s" -> {
                    try {
                        return strings.getItemAt(Integer.parseInt(raw.trim())).getString();
                    } catch (RuntimeException e) {
                        return "";
                    }
                }
                case "b" -> {
                    return "1".equals(raw.trim()) ? "TRUE" : "FALSE";
                }
                default -> {
                    // str (the cached text of a formula), inlineStr, e (an error such as #N/A), d (a date text)
                    return raw;
                }
            }
        }

        private static String plainNumber(String raw) {
            String t = raw.trim();
            if (t.isEmpty()) {
                return "";
            }
            try {
                BigDecimal d = new BigDecimal(t).stripTrailingZeros();
                return d.scale() <= 0 ? d.toBigInteger().toString() : d.toPlainString();
            } catch (NumberFormatException e) {
                return t;
            }
        }

        /** "B7" is column 1 (0-based). */
        private static int columnOf(String ref) {
            int col = 0;
            for (int i = 0; i < ref.length(); i++) {
                char c = ref.charAt(i);
                if (c >= 'A' && c <= 'Z') {
                    col = col * 26 + (c - 'A' + 1);
                } else if (c >= 'a' && c <= 'z') {
                    col = col * 26 + (c - 'a' + 1);
                } else {
                    break;
                }
                if (col > 10_000) {
                    break;
                }
            }
            return Math.max(col - 1, 0);
        }
    }
}
