package com.kursbul.api.util.export;

import org.apache.poi.ss.util.CellReference;

/**
 * A formula of our own. Only {@link XlsxCalc} and {@link XlsxSummary} make one, from cell addresses and numbers: a text from a user (a course
 * name, a student name, a note) is never part of a formula, so a name can neither break nor inject one.
 */
public final class XlsxFormula {

    private final String text;

    XlsxFormula(String text) {
        this.text = text;
    }

    String text() {
        return text;
    }

    /** A cell of the summary page, both counted from 0. */
    public record Ref(int row, int col) {

        String address() {
            return new CellReference(row, col, true, true).formatAsString();
        }
    }

    /** part / (sum of whole); 0 when the whole is 0. */
    public static XlsxFormula share(Ref part, Ref... whole) {
        StringBuilder sum = new StringBuilder();
        for (Ref r : whole) {
            sum.append(sum.isEmpty() ? "" : "+").append(r.address());
        }
        return new XlsxFormula("IF((" + sum + ")=0,0," + part.address() + "/(" + sum + "))");
    }

    /** part / (part + other); 0 when both are 0. {@code other} null = 0. */
    public static XlsxFormula shareOfBoth(Ref part, XlsxFormula other) {
        String whole = "(" + part.address() + (other == null ? "" : "+" + other.text) + ")";
        return new XlsxFormula("IF(" + whole + "=0,0," + part.address() + "/" + whole + ")");
    }

    /** sum / count; 0 when the count is 0. */
    public static XlsxFormula average(XlsxFormula sum, Ref count) {
        return new XlsxFormula("IF(" + count.address() + "=0,0,(" + sum.text + ")/" + count.address() + ")");
    }

    /** The sum of a block of cells. */
    public static XlsxFormula sum(Ref first, Ref last) {
        return new XlsxFormula("SUM(" + first.address() + ":" + last.address() + ")");
    }

    /** part / (sum of a block of cells); 0 when that is 0. */
    public static XlsxFormula shareOfSum(Ref part, Ref first, Ref last) {
        String sum = sum(first, last).text;
        return new XlsxFormula("IF(" + sum + "=0,0," + part.address() + "/" + sum + ")");
    }
}
