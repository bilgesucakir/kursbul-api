package com.kursbul.api.util.export;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * The hidden sheet behind the yellow filter boxes of the summary page: the counts and sums per combination of keys (course number, month number, ...),
 * one row each. The summary formulas add up these rows. The keys are numbers from 1 on, so a course name with {@code *}, {@code <} or a comma works
 * like any other, two courses with one name stay apart, and the file stays small (one row per course and month, not per record).
 */
public final class XlsxCalc {

    static final String SHEET = "Hesap";

    private final XSSFSheet sheet;
    private final int keys;
    private final int measures;
    private final Map<List<Integer>, double[]> totals = new LinkedHashMap<>();
    /** The first free column for the filter lists, right of the numbers. */
    private int listCol;
    private int lastRow = -1;

    /** @param keys how many keys a row has, {@code measures} how many numbers */
    XlsxCalc(XSSFWorkbook book, int keys, int measures) {
        this.sheet = book.createSheet(SHEET);
        this.keys = keys;
        this.measures = measures;
        this.listCol = keys + measures + 1;
        book.setSheetHidden(book.getSheetIndex(sheet), true);
    }

    /** Adds {@code amount} to one number of the row with these keys. */
    public void add(int measure, double amount, int... key) {
        if (lastRow >= 0 || key.length != keys) {
            throw new IllegalStateException("The rows are written already, or a wrong number of keys: " + Arrays.toString(key));
        }
        totals.computeIfAbsent(Arrays.stream(key).boxed().toList(), k -> new double[measures])[measure] += amount;
    }

    /** Writes the rows; call it after the last {@link #add} and before the first formula. */
    public XlsxCalc write() {
        int r = 0;
        for (Map.Entry<List<Integer>, double[]> e : totals.entrySet()) {
            Row row = row(r++);
            for (int i = 0; i < keys; i++) {
                row.createCell(i).setCellValue(e.getKey().get(i));
            }
            for (int i = 0; i < measures; i++) {
                row.createCell(keys + i).setCellValue(e.getValue()[i]);
            }
        }
        lastRow = Math.max(r - 1, 0);
        return this;
    }

    /** One condition of a sum: key number {@code key} equals a value, or what a filter box says. */
    public record When(int key, String criterion) {

        public static When is(int key, int value) {
            return new When(key, String.valueOf(value));
        }
    }

    /** The sum of one number over the rows that meet every condition (a null condition is skipped). */
    public XlsxFormula sum(int measure, When... conditions) {
        StringBuilder f = new StringBuilder(column(keys + measure));
        boolean any = false;
        for (When w : conditions) {
            if (w != null) {
                f.append(',').append(column(w.key())).append(',').append(w.criterion());
                any = true;
            }
        }
        return new XlsxFormula((any ? "SUMIFS(" : "SUM(") + f + ")");
    }

    /** The sum over several values of one key (all "waiting" statuses). */
    public XlsxFormula sumOver(int measure, int key, List<Integer> values, When... conditions) {
        StringBuilder f = new StringBuilder("0");
        for (int v : values) {
            When[] all = Arrays.copyOf(conditions, conditions.length + 1);
            all[conditions.length] = When.is(key, v);
            f.append('+').append(sum(measure, all).text());
        }
        return new XlsxFormula(f.toString());
    }

    /**
     * Puts the choices of a filter box on this sheet. The first choice is "all".
     *
     * @param box the address of the yellow box, with its sheet name
     */
    Choices choices(int key, String box, String all, List<String> options) {
        int text = listCol;
        int number = listCol + 1;
        int result = listCol + 2;
        listCol += 4;
        Row first = row(0);
        first.createCell(text).setCellValue(all);
        first.createCell(number).setCellValue(0);
        for (int i = 0; i < options.size(); i++) {
            Row row = row(i + 1);
            row.createCell(text).setCellValue(options.get(i));
            row.createCell(number).setCellValue(i + 1);
        }
        String texts = range(text, options.size());
        // "=" compares whole texts: MATCH would read * and ? in a course name as wildcards.
        Cell picked = first.createCell(result);
        picked.setCellFormula("SUMPRODUCT((" + texts + "=" + box + ")*" + range(number, options.size()) + ")");
        Cell criterion = row(1).createCell(result);
        String p = address(0, result);
        criterion.setCellFormula("IF(" + p + "=0,\">0\"," + p + ")");
        return new Choices(new When(key, address(1, result)), texts);
    }

    record Choices(When when, String listRange) {
    }

    /** The names as the filter boxes show them: safe as a cell text, and a repeated name (also in another case) gets a number. */
    public static List<String> labels(String all, List<String> names) {
        Set<String> used = new HashSet<>(Set.of(fold(all)));
        List<String> out = new ArrayList<>();
        for (String name : names) {
            String base = SafeText.text(name == null || name.isBlank() ? "Adsız" : name.strip());
            String label = base;
            for (int n = 2; !used.add(fold(label)); n++) {
                label = base + " (" + n + ")";
            }
            out.add(label);
        }
        return out;
    }

    private static String fold(String s) {
        return s.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }

    XSSFSheet sheet() {
        return sheet;
    }

    private String column(int col) {
        if (lastRow < 0) {
            throw new IllegalStateException("write() first");
        }
        return range(col, lastRow);
    }

    private static String range(int col, int last) {
        return address(0, col) + ":" + new CellReference(last, col, true, true).formatAsString();
    }

    private static String address(int row, int col) {
        return SHEET + "!" + new CellReference(row, col, true, true).formatAsString();
    }

    private Row row(int r) {
        Row row = sheet.getRow(r);
        return row == null ? sheet.createRow(r) : row;
    }
}
