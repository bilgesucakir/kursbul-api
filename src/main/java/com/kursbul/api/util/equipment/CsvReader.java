package com.kursbul.api.util.equipment;

import java.util.ArrayList;
import java.util.List;

/**
 * A small, careful CSV reader for the equipment upload (doc 34). No library: quoted fields ("..."), a doubled quote inside a quoted field is one
 * quote, a quoted field may hold the separator and line breaks, the separator is {@code ;}, {@code ,} or a tab (found from the heading row, or from an
 * Excel {@code sep=;} first line), line breaks are LF, CRLF or CR, a UTF-8 byte order mark is dropped, blank lines are skipped. A quote inside an
 * unquoted field is an ordinary character. Nothing here ever evaluates a cell.
 */
public final class CsvReader {

    private CsvReader() {
    }

    /** The result: the non-blank rows (at most {@code maxRows}) and whether there were more. */
    public record Result(List<SheetRow> rows, boolean truncated) {
    }

    /** The CSV text has a quoted field that never ends. */
    public static final class MalformedCsvException extends RuntimeException {
        public MalformedCsvException() {
            super("A quoted field is not closed.", null, false, false);
        }
    }

    /**
     * Reads the text. {@code maxRows} counts non-blank rows, the heading row included; the first row after that sets {@code truncated} and stops the
     * reading (so a huge file is not turned into a huge list).
     */
    public static Result read(String text, int maxRows) {
        String t = text;
        if (!t.isEmpty() && t.charAt(0) == '﻿') {
            t = t.substring(1);
        }
        char delimiter = 0;
        // Excel's hint line: "sep=;"
        if (t.startsWith("sep=") && t.length() >= 5) {
            int eol = indexOfEol(t);
            if (eol == 5) {
                delimiter = t.charAt(4);
                t = t.substring(skipEol(t, eol));
            }
        }
        if (delimiter == 0) {
            delimiter = detectDelimiter(t);
        }

        List<SheetRow> rows = new ArrayList<>();
        List<String> cells = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean fieldStarted = false;
        int line = 0;
        int n = t.length();
        for (int i = 0; i < n; i++) {
            char c = t.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < n && t.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == '"' && !fieldStarted) {
                quoted = true;
                fieldStarted = true;
            } else if (c == delimiter) {
                cells.add(field.toString());
                field.setLength(0);
                fieldStarted = false;
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < n && t.charAt(i + 1) == '\n') {
                    i++;
                }
                cells.add(field.toString());
                field.setLength(0);
                fieldStarted = false;
                line++;
                if (!addRow(rows, cells, line, maxRows)) {
                    return new Result(rows, true);
                }
                cells = new ArrayList<>();
            } else {
                field.append(c);
                fieldStarted = true;
            }
        }
        if (quoted) {
            throw new MalformedCsvException();
        }
        if (fieldStarted || !cells.isEmpty()) {
            cells.add(field.toString());
            line++;
            if (!addRow(rows, cells, line, maxRows)) {
                return new Result(rows, true);
            }
        }
        return new Result(rows, false);
    }

    /** Adds the row unless it is blank; false when the row limit is passed. */
    private static boolean addRow(List<SheetRow> rows, List<String> cells, int line, int maxRows) {
        boolean blank = true;
        for (String c : cells) {
            if (!c.isBlank()) {
                blank = false;
                break;
            }
        }
        if (blank) {
            return true;
        }
        if (rows.size() >= maxRows) {
            return false;
        }
        rows.add(new SheetRow(line, List.copyOf(cells)));
        return true;
    }

    /** The separator of the first record: the one of {@code ; , tab} that occurs most outside quotes ({@code ;} wins a tie: it is what Turkish Excel writes). */
    static char detectDelimiter(String t) {
        int semicolons = 0;
        int commas = 0;
        int tabs = 0;
        boolean quoted = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '"') {
                quoted = !quoted;
            } else if (!quoted) {
                if (c == '\n' || c == '\r') {
                    if (semicolons + commas + tabs > 0) {
                        break;
                    }
                } else if (c == ';') {
                    semicolons++;
                } else if (c == ',') {
                    commas++;
                } else if (c == '\t') {
                    tabs++;
                }
            }
        }
        if (semicolons >= commas && semicolons >= tabs && semicolons > 0) {
            return ';';
        }
        if (commas >= tabs && commas > 0) {
            return ',';
        }
        return tabs > 0 ? '\t' : ';';
    }

    private static int indexOfEol(String t) {
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '\n' || c == '\r') {
                return i;
            }
        }
        return t.length();
    }

    private static int skipEol(String t, int eol) {
        int i = eol;
        if (i < t.length() && t.charAt(i) == '\r') {
            i++;
        }
        if (i < t.length() && t.charAt(i) == '\n') {
            i++;
        }
        return i;
    }
}
