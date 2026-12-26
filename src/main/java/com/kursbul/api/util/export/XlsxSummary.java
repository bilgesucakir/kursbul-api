package com.kursbul.api.util.export;

import com.kursbul.api.util.export.XlsxCalc.Choices;
import com.kursbul.api.util.export.XlsxCalc.When;
import com.kursbul.api.util.export.XlsxFormula.Ref;
import com.kursbul.api.util.export.XlsxSheet.Styled;
import com.kursbul.api.util.export.XlsxStyles.Format;
import com.kursbul.api.util.export.XlsxStyles.Look;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataValidation;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * The first page of a file, "Özet": a banner, yellow filter boxes, number cards, small tables and charts, printed on one page (doc 24 section 4a).
 * It is written from top to bottom; {@link #next()} is the next free row. A cell takes a text (through {@link SafeText}), a number or an
 * {@link XlsxFormula}.
 */
public final class XlsxSummary {

    static final String SHEET = "Özet";
    /** How many rows of a long table a chart shows. */
    public static final int CHART_ROWS = 12;

    private final XSSFSheet sheet;
    private final XlsxStyles styles;
    private final int columns;
    private int next;

    /** @param widths the column widths in characters; the banner goes over all of them */
    XlsxSummary(XSSFWorkbook book, XlsxStyles styles, int... widths) {
        this.sheet = book.createSheet(SHEET);
        this.styles = styles;
        this.columns = widths.length;
        XlsxSheet.page(sheet, true);
        sheet.setDisplayGridlines(false);
        for (int i = 0; i < widths.length; i++) {
            sheet.setColumnWidth(i, widths[i] * 256);
        }
    }

    public int next() {
        return next;
    }

    public XlsxSummary skip(int rows) {
        next += rows;
        return this;
    }

    public XlsxSummary banner(String title, String subtitle) {
        XlsxStyles.banner(sheet, styles, title, subtitle, columns);
        next = 3;
        return this;
    }

    /**
     * A yellow box with a dropdown. It returns the condition for {@link XlsxCalc#sum}, or null (no box) when there are fewer than two choices.
     *
     * @param key    the key of the hidden sheet that the choice filters; option number 1 is the first of {@code options}
     */
    public When filter(XlsxCalc calc, int key, String label, String all, List<String> options) {
        if (options.size() < 2) {
            return null;
        }
        int r = next++;
        put(r, 0, new Styled(label, Format.GENERAL, Look.BOLD));
        put(r, 1, new Styled(all, Format.GENERAL, Look.PICKER));
        String box = "'" + SHEET + "'!" + new CellReference(r, 1, true, true).formatAsString();
        Choices choices = calc.choices(key, box, all, options);
        var helper = sheet.getDataValidationHelper();
        DataValidation list = helper.createValidation(helper.createFormulaListConstraint(choices.listRange()), new CellRangeAddressList(r, r, 1, 1));
        list.setShowErrorBox(true);
        list.createErrorBox("Listeden seçin", "Lütfen açılan listeden bir seçenek seçin.");
        list.setSuppressDropDownArrow(true); // POI: true = the arrow is shown
        sheet.addValidationData(list);
        return choices.when();
    }

    /** The grey line next to the first filter box. */
    public XlsxSummary filterHint(int row, String text) {
        put(row, 2, new Styled(text, Format.GENERAL, Look.MUTED));
        return this;
    }

    /** One number card: a label over a number. */
    public record Card(String label, Object value, Format format) {
    }

    /** A row of cards; returns the row of the numbers. */
    public int cards(Card... cards) {
        int r = next;
        for (int i = 0; i < cards.length; i++) {
            put(r, i, new Styled(cards[i].label(), Format.GENERAL, Look.CARD_LABEL));
            put(r + 1, i, new Styled(cards[i].value(), cards[i].format(), Look.CARD_VALUE));
        }
        sheet.getRow(r).setHeightInPoints(18);
        sheet.getRow(r + 1).setHeightInPoints(28);
        next += 3;
        return r + 1;
    }

    public XlsxSummary note(String text) {
        put(next++, 0, new Styled(text, Format.GENERAL, Look.MUTED));
        return this;
    }

    /** The first row a {@link #table} that is written next will have (below its title and heading). */
    public int tableTop() {
        return next + 2;
    }

    /** A small table with a title; the first column is text, {@code formats} are the ones of the columns after it. Leaves one row free below. */
    public XlsxSummary table(String title, List<String> head, List<Format> formats, List<Object[]> rows, Object[] total) {
        put(next++, 0, new Styled(title, Format.GENERAL, Look.HEADING));
        int longest = 0;
        for (int i = 0; i < head.size(); i++) {
            put(next, i, new Styled(head.get(i), Format.GENERAL, i == 0 ? Look.HEAD : Look.HEAD_RIGHT));
            longest = Math.max(longest, head.get(i).length() + 2 - sheet.getColumnWidth(i) / 256);
        }
        if (longest > 0) {
            sheet.getRow(next).setHeightInPoints(30); // two lines
        }
        next++;
        for (Object[] row : rows) {
            line(row, formats, Look.TEXT);
        }
        if (total != null) {
            line(total, formats, Look.TOTAL);
        }
        next++;
        return this;
    }

    private void line(Object[] row, List<Format> formats, Look look) {
        for (int i = 0; i < row.length; i++) {
            put(next, i, row[i] instanceof Styled s ? s : new Styled(row[i], i == 0 ? Format.GENERAL : formats.get(i - 1), look));
        }
        next++;
    }

    public XlsxSummary bars(int firstRow, int lastRow, int col) {
        XlsxChart.dataBars(sheet, firstRow, lastRow, col);
        return this;
    }

    /** Draws a chart without moving {@link #next()}. */
    public XlsxSummary chart(XlsxChart chart, int col1, int row1, int col2, int row2) {
        chart.draw(sheet, col1, row1, col2, row2);
        return this;
    }

    private void put(int r, int col, Styled cell) {
        Row row = sheet.getRow(r) == null ? sheet.createRow(r) : sheet.getRow(r);
        Cell c = row.createCell(col);
        c.setCellStyle(styles.style(cell.look() == null ? Look.TEXT : cell.look(), cell.format()));
        switch (cell.value()) {
            case null -> { }
            case XlsxFormula f -> c.setCellFormula(f.text());
            case Number n -> c.setCellValue(n.doubleValue());
            default -> c.setCellValue(SafeText.text(String.valueOf(cell.value())));
        }
    }

    /** Stores the results next to the formulas, for programs that do not calculate (a phone's preview). */
    void calculate(XSSFFormulaEvaluator evaluator) {
        for (Row row : sheet) {
            for (Cell c : row) {
                if (c.getCellType() == CellType.FORMULA) {
                    evaluator.evaluateFormulaCell(c);
                }
            }
        }
    }
}
