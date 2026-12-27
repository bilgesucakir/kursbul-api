package com.kursbul.api.util.export;

import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxStyles.Look;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.AreaReference;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFConditionalFormattingRule;
import org.apache.poi.xssf.usermodel.XSSFTable;
import org.apache.poi.xssf.usermodel.XSSFBorderFormatting;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * A small writer on top of a POI sheet. Every text goes through {@link SafeText} and is set with {@code setCellValue(String)}
 * (a string cell); this class never calls {@code setCellFormula} (only {@link XlsxSummary} and {@link XlsxCalc} do, with our own {@link XlsxFormula}s). Column widths come from
 * the text lengths (POI's {@code autoSizeColumn} needs AWT fonts, which a server may not have).
 */
public final class XlsxSheet {

    private static final int MAX_COLUMNS = 400;

    private final XSSFSheet sheet;
    private final XlsxStyles styles;
    private final int[] widths = new int[MAX_COLUMNS];
    private final boolean[] numeric = new boolean[MAX_COLUMNS];
    private int next;
    /** The heading row of the list with filter buttons; -1 = none. */
    private int listTop = -1;
    private int listColumns;
    /** The last row of the list; -1 = the last row of the sheet. */
    private int listBottom = -1;
    private boolean mutedRow;

    public XlsxSheet(XSSFWorkbook book, String name, XlsxStyles styles) {
        this.sheet = book.createSheet(name);
        this.styles = styles;
        page(sheet, false);
    }

    /** A4 landscape, as wide as one page; {@code onePage} = also as high as one page. */
    static void page(XSSFSheet sheet, boolean onePage) {
        sheet.setDefaultRowHeightInPoints(16);
        sheet.setFitToPage(true);
        PrintSetup print = sheet.getPrintSetup();
        print.setPaperSize(PrintSetup.A4_PAPERSIZE);
        print.setLandscape(true);
        print.setFitHeight((short) (onePage ? 1 : 0));
    }

    /** A bold line above a table (a section name). */
    public XlsxSheet title(String text) {
        Row row = sheet.createRow(next++);
        Cell c = row.createCell(0);
        c.setCellValue(SafeText.text(text));
        c.setCellStyle(styles.style(Look.HEADING, Format.GENERAL));
        return this;
    }

    /** A plain line that may run over the next columns (it does not make its column wide). */
    public XlsxSheet text(String text) {
        Cell c = sheet.createRow(next++).createCell(0);
        c.setCellValue(SafeText.text(text));
        c.setCellStyle(styles.style(Look.TEXT, Format.GENERAL));
        return this;
    }

    /** The navy band on top of a page that is made for reading or printing. */
    public XlsxSheet banner(String title, String subtitle, int columns) {
        XlsxStyles.banner(sheet, styles, title, subtitle, columns);
        sheet.setDisplayGridlines(false);
        next = 3;
        return this;
    }

    /** A grey line of explanation. */
    public XlsxSheet note(String text) {
        Cell c = sheet.createRow(next++).createCell(0);
        c.setCellValue(SafeText.text(text));
        c.setCellStyle(styles.style(Look.MUTED, Format.GENERAL));
        return this;
    }

    public XlsxSheet blank() {
        next++;
        return this;
    }

    public XlsxSheet header(String... names) {
        Row row = sheet.createRow(next++);
        for (int i = 0; i < names.length; i++) {
            Cell c = row.createCell(i);
            c.setCellValue(SafeText.text(names[i]));
            c.setCellStyle(styles.style(Look.HEAD, Format.GENERAL));
            widen(i, names[i].length() + 2);
        }
        return this;
    }

    /** The heading of the one list of the sheet: it stays in view and has a filter button on every column. */
    public XlsxSheet list(String... names) {
        listTop = next;
        listColumns = names.length;
        header(names);
        for (int i = 0; i < names.length; i++) {
            widen(i, names[i].length() + 5); // room for the button
        }
        sheet.getRow(listTop).setHeightInPoints(22);
        return freeze();
    }

    /** The list ends here: rows after this (a total) are outside the filter. */
    public XlsxSheet endList() {
        listBottom = next - 1;
        return this;
    }

    /** Freezes the rows above the next one (the header). */
    public XlsxSheet freeze() {
        sheet.createFreezePane(0, next);
        return this;
    }

    /** Keeps the first column and the rows above {@code rows} in view, and prints {@code wide} pages side by side. */
    public XlsxSheet wide(int rows, int wide) {
        sheet.createFreezePane(1, rows);
        sheet.getPrintSetup().setFitWidth((short) wide);
        sheet.setRepeatingColumns(CellRangeAddress.valueOf("A:A"));
        return this;
    }

    /** Bars inside a percent column of the list; call it after the last row. */
    public XlsxSheet bars(int col) {
        XlsxChart.dataBars(sheet, listTop + 1, next - 1, col);
        return this;
    }

    /** A chart below the last row, {@code columns} wide, over the rows of the list. */
    public XlsxSheet chartBelow(String title, int columns, long max, XlsxChart.Series... series) {
        if (next - 1 > listTop) {
            new XlsxChart(title, false, false, false, listTop + 1, next - 1, List.of(series), max).draw(sheet, 0, next + 1, columns, next + 18);
        }
        return this;
    }

    /** A row in grey (a cancelled record). */
    public XlsxSheet greyRow(Object... values) {
        mutedRow = true;
        row(values);
        mutedRow = false;
        return this;
    }

    /**
     * Strings, numbers, dates and null (empty cell). A {@code Phone} marks a phone number, {@code Styled} gives a number format or a colour.
     * Anything else is a bug and written as text.
     */
    public XlsxSheet row(Object... values) {
        Row row = sheet.createRow(next++);
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                write(row.createCell(i), i, values[i]);
            }
        }
        return this;
    }

    /** The bold sum below a list, in every column (null = an empty cell of the band). */
    public XlsxSheet totalRow(Object... values) {
        Row row = sheet.createRow(next++);
        for (int i = 0; i < values.length; i++) {
            Format format = values[i] instanceof Styled s ? s.format() : Format.GENERAL;
            write(row.createCell(i), i, new Styled(values[i] instanceof Styled s ? s.value() : values[i], format, Look.TOTAL));
        }
        return this;
    }

    private void write(Cell c, int i, Object value) {
        Look look = mutedRow ? Look.MUTED : Look.TEXT;
        Format format = Format.GENERAL;
        Object v = value;
        if (v instanceof Styled s) {
            look = s.look() == null ? look : s.look();
            format = s.format();
            v = s.value();
        }
        if (v instanceof LocalDate d) {
            c.setCellValue(d);
            c.setCellStyle(styles.style(look, Format.DATE));
            widen(i, 12);
            return;
        }
        if (v instanceof Number n) {
            c.setCellValue(n.doubleValue());
            widen(i, 10);
            if (i < MAX_COLUMNS) {
                numeric[i] = true;
            }
        } else {
            String t = switch (v) {
                case null -> null;
                case Phone p -> SafeText.phone(p.value());
                case Boolean b -> b ? "Evet" : "Hayır";
                default -> SafeText.text(String.valueOf(v));
            };
            if (t != null) {
                c.setCellValue(t);
                widen(i, t.length() + 2);
            }
        }
        c.setCellStyle(styles.style(look, format));
    }

    /** Applies the collected widths (at most 60 characters wide), the filter buttons and the thin lines of the list. */
    public void finish() {
        for (int i = 0; i < widths.length; i++) {
            if (widths[i] > 0) {
                sheet.setColumnWidth(i, Math.min(widths[i], 60) * 256);
            }
        }
        if (listTop < 0) {
            return;
        }
        for (int i = 0; i < Math.min(listColumns, MAX_COLUMNS); i++) {
            if (numeric[i]) {
                sheet.getRow(listTop).getCell(i).setCellStyle(styles.style(Look.HEAD_RIGHT, Format.GENERAL));
            }
        }
        int last = Math.max(listBottom < 0 ? next - 1 : listBottom, listTop);
        if (last == listTop) {
            sheet.setAutoFilter(new CellRangeAddress(listTop, last, 0, listColumns - 1)); // an Excel table needs at least one row
        } else {
            table(last);
            var formats = sheet.getSheetConditionalFormatting();
            XSSFConditionalFormattingRule rule = formats.createConditionalFormattingRule("TRUE");
            XSSFBorderFormatting line = rule.createBorderFormatting();
            line.setBorderBottom(BorderStyle.THIN);
            line.setBottomBorderColor(XlsxStyles.color(XlsxStyles.LINE));
            formats.addConditionalFormatting(new CellRangeAddress[]{new CellRangeAddress(listTop + 1, last, 0, listColumns - 1)}, rule);
        }
    }

    /** The list as a real Excel table: filter and sort buttons on every column, and one click to a pivot table. */
    private void table(int last) {
        AreaReference area = new AreaReference(new CellReference(listTop, 0), new CellReference(last, listColumns - 1), SpreadsheetVersion.EXCEL2007);
        XSSFTable table = sheet.createTable(area);
        String name = "Liste" + (sheet.getWorkbook().getSheetIndex(sheet) + 1);
        table.setName(name);
        table.setDisplayName(name);
        table.getCTTable().addNewAutoFilter().setRef(area.formatAsString());
        table.updateHeaders();
    }

    private void widen(int col, int chars) {
        if (col < widths.length && chars > widths[col]) {
            widths[col] = chars;
        }
    }

    /** Marks a value as a phone number. */
    public record Phone(String value) {
    }

    /** A value with a number format and, when {@code look} is not null, a colour. */
    public record Styled(Object value, Format format, Look look) {

        public static Styled percent(BigDecimal fraction) {
            return new Styled(fraction, Format.PERCENT, null);
        }

        public static Styled of(Object value, Format format) {
            return new Styled(value, format, null);
        }

        public Styled redIf(boolean red) {
            return red ? new Styled(value, format, Look.RED) : this;
        }
    }
}
