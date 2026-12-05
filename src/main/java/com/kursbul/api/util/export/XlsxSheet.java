package com.kursbul.api.util.export;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * A small writer on top of a POI sheet. Every text goes through {@link SafeText} and is set with {@code setCellValue(String)}
 * (a string cell); this class never calls {@code setCellFormula}. Column widths come from the text lengths (POI's
 * {@code autoSizeColumn} needs AWT fonts, which a server may not have).
 */
public final class XlsxSheet {

    private final Sheet sheet;
    private final CellStyle header;
    private final CellStyle date;
    private final CellStyle title;
    private final int[] widths = new int[40];
    private int next;

    public XlsxSheet(XSSFWorkbook book, String name, XlsxStyles styles) {
        this.sheet = book.createSheet(name);
        this.header = styles.header();
        this.date = styles.date();
        this.title = styles.title();
    }

    /** A bold line above a table (a section name). */
    public XlsxSheet title(String text) {
        Row row = sheet.createRow(next++);
        Cell c = row.createCell(0);
        c.setCellValue(SafeText.text(text));
        c.setCellStyle(title);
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
            c.setCellStyle(header);
            widen(i, names[i].length() + 2);
        }
        return this;
    }

    /** Freezes the rows above the next one (the header). */
    public XlsxSheet freeze() {
        sheet.createFreezePane(0, next);
        return this;
    }

    /**
     * Strings, numbers, dates and null (empty cell). A {@code Phone} marks a phone number. Anything else is a bug and
     * written as text.
     */
    public XlsxSheet row(Object... values) {
        Row row = sheet.createRow(next++);
        for (int i = 0; i < values.length; i++) {
            Object v = values[i];
            if (v == null) {
                continue;
            }
            Cell c = row.createCell(i);
            if (v instanceof Phone p) {
                String t = SafeText.phone(p.value());
                c.setCellValue(t);
                widen(i, t.length() + 2);
            } else if (v instanceof String s) {
                String t = SafeText.text(s);
                c.setCellValue(t);
                widen(i, t.length() + 2);
            } else if (v instanceof LocalDate d) {
                c.setCellValue(d);
                c.setCellStyle(date);
                widen(i, 12);
            } else if (v instanceof BigDecimal b) {
                c.setCellValue(b.doubleValue());
                widen(i, 10);
            } else if (v instanceof Number n) {
                c.setCellValue(n.doubleValue());
                widen(i, 10);
            } else if (v instanceof Boolean b) {
                String t = b ? "Evet" : "Hayır";
                c.setCellValue(t);
                widen(i, t.length() + 2);
            } else {
                String t = SafeText.text(String.valueOf(v));
                c.setCellValue(t);
                widen(i, t.length() + 2);
            }
        }
        return this;
    }

    /** Applies the collected widths (at most 60 characters wide). */
    public void finish() {
        for (int i = 0; i < widths.length; i++) {
            if (widths[i] > 0) {
                sheet.setColumnWidth(i, Math.min(widths[i], 60) * 256);
            }
        }
    }

    private void widen(int col, int chars) {
        if (col < widths.length && chars > widths[col]) {
            widths[col] = chars;
        }
    }

    /** Marks a value as a phone number. */
    public record Phone(String value) {
    }
}
