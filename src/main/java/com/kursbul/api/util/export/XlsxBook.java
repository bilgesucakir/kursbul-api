package com.kursbul.api.util.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFFormulaEvaluator;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** One Excel file in the Kursbul look (doc 24 section 4a). The sheets appear in the order they are asked for, so {@link #summary} comes first. */
public final class XlsxBook implements AutoCloseable {

    private final XSSFWorkbook book = new XSSFWorkbook();
    private final XlsxStyles styles = XlsxStyles.of(book);
    private XlsxSummary summary;
    private XlsxCalc calc;

    /** The page "Özet". */
    public XlsxSummary summary(int... widths) {
        summary = new XlsxSummary(book, styles, widths);
        return summary;
    }

    /**
     * The file opens on its first list, the page "Özet" comes after the lists (before "Bilgi"). Every file but the statistics one (owner, 2026-12-27: plain
     * tables one can filter; charts only in the statistics file).
     */
    public XlsxBook tablesFirst() {
        for (String name : new String[]{"Özet", calc == null ? null : calc.sheet().getSheetName(), "Bilgi"}) {
            if (name != null) {
                book.setSheetOrder(name, book.getNumberOfSheets() - 1);
            }
        }
        book.setActiveSheet(0);
        book.setSelectedTab(0);
        return this;
    }

    public XlsxSheet sheet(String name) {
        return new XlsxSheet(book, name, styles);
    }

    /** The hidden sheet the filter boxes of the summary count from. */
    public XlsxCalc calc(int keys, int measures) {
        calc = new XlsxCalc(book, keys, measures);
        return calc;
    }

    /** The last sheet, "Bilgi", with the KVKK warning on top; the caller adds the facts of the file and calls {@code finish()}. */
    public XlsxSheet info() {
        return sheet("Bilgi").title("Kişisel veri uyarısı")
                .text("Bu dosya kişisel veri içerebilir, çocuklara ait veriler de dahil.")
                .text("Dosyayı indirdiğiniz andan itibaren KVKK kapsamında veri sorumlusu sizsiniz.")
                .text("Dosyayı yalnızca kursun işleyişi için kullanın, yetkisiz kişilerle paylaşmayın ve işiniz bitince silin.")
                .blank().title("Dosya");
    }

    public byte[] bytes() {
        if (calc != null) {
            XSSFFormulaEvaluator evaluator = new XSSFFormulaEvaluator(book);
            for (Row row : calc.sheet()) {
                for (Cell c : row) {
                    if (c.getCellType() == CellType.FORMULA) {
                        evaluator.evaluateFormulaCell(c);
                    }
                }
            }
            if (summary != null) {
                summary.calculate(evaluator);
            }
            book.setForceFormulaRecalculation(true);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            book.write(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    @Override
    public void close() {
        try {
            book.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
