package com.kursbul.api.util.export;

import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** The look of the Excel exports (doc 24 section 4a): one style per pair of {@link Look} and {@link Format}, made once per workbook. */
public final class XlsxStyles {

    static final String NAVY = "00285A";
    static final String INK = "14213A";
    static final String MUTED_INK = "5B6780";
    static final String LINE = "E3E7EE";
    static final String BAR = "9CC7FF";
    private static final String WHITE = "FFFFFF";

    /** What a cell is on the page. */
    public enum Look {
        TEXT, BOLD, MUTED, HEADING, TITLE, SUBTITLE, HEAD, HEAD_RIGHT, CARD_LABEL, CARD_VALUE, PICKER, TOTAL, RED, GREEN
    }

    /** How a value is written. {@code MONEY} has no decimals, {@code MONEY_EXACT} two. */
    public enum Format {
        GENERAL(null), INT("#,##0"), PERCENT("0%"), CHANGE("+0%;-0%;0%"), DECIMAL("0.0"), MONEY("#,##0 \"₺\";-#,##0 \"₺\";\"–\""),
        MONEY_EXACT("#,##0.00 \"₺\";-#,##0.00 \"₺\";\"–\""), DATE("dd.mm.yyyy"), CENTER(null);

        private final String pattern;

        Format(String pattern) {
            this.pattern = pattern;
        }
    }

    private record Key(Look look, Format format) {
    }

    private final XSSFWorkbook book;
    private final Map<Key, CellStyle> styles = new HashMap<>();
    private final Map<Short, CellStyle> lined = new HashMap<>();

    private XlsxStyles(XSSFWorkbook book) {
        this.book = book;
    }

    public static XlsxStyles of(XSSFWorkbook book) {
        return new XlsxStyles(book);
    }

    CellStyle style(Look look, Format format) {
        return styles.computeIfAbsent(new Key(look, format), this::make);
    }

    /** The same style with the thin line of a list under it. */
    CellStyle lined(CellStyle style) {
        return lined.computeIfAbsent(style.getIndex(), i -> {
            XSSFCellStyle s = book.createCellStyle();
            s.cloneStyleFrom(style);
            s.setBorderBottom(BorderStyle.THIN);
            s.setBottomBorderColor(color(LINE));
            return s;
        });
    }

    private CellStyle make(Key key) {
        XSSFCellStyle s = book.createCellStyle();
        XSSFFont f = book.createFont();
        f.setFontName("Arial");
        f.setFontHeightInPoints((short) 10);
        f.setColor(color(INK));
        s.setVerticalAlignment(VerticalAlignment.CENTER);
        switch (key.look()) {
            case TEXT -> { }
            case BOLD -> f.setBold(true);
            case MUTED -> f.setColor(color(MUTED_INK));
            case HEADING -> {
                f.setBold(true);
                f.setFontHeightInPoints((short) 12);
            }
            case TITLE -> {
                f.setBold(true);
                f.setFontHeightInPoints((short) 18);
                f.setColor(color(WHITE));
                fill(s, NAVY);
                s.setIndention((short) 1);
            }
            case SUBTITLE -> {
                f.setColor(color("D5E3F7"));
                fill(s, NAVY);
                s.setIndention((short) 1);
            }
            case HEAD, HEAD_RIGHT -> {
                f.setBold(true);
                f.setColor(color(WHITE));
                fill(s, NAVY);
                s.setWrapText(true);
            }
            case CARD_LABEL, CARD_VALUE -> {
                boolean value = key.look() == Look.CARD_VALUE;
                f.setBold(value);
                f.setFontHeightInPoints((short) (value ? 16 : 9));
                f.setColor(color(value ? NAVY : MUTED_INK));
                fill(s, "EAF1FB");
                s.setIndention((short) 1);
            }
            case PICKER -> {
                f.setBold(true);
                fill(s, "FFF6C2");
                s.setBorderTop(BorderStyle.THIN);
                s.setBorderBottom(BorderStyle.THIN);
                s.setBorderLeft(BorderStyle.THIN);
                s.setBorderRight(BorderStyle.THIN);
            }
            case TOTAL -> {
                f.setBold(true);
                fill(s, "F3F5F8");
                s.setBorderTop(BorderStyle.THIN);
            }
            case RED -> {
                f.setColor(color("B3261E"));
                fill(s, "FDE7E5");
            }
            case GREEN -> {
                f.setColor(color("12764A"));
                fill(s, "DDF8EA");
            }
        }
        if (key.format().pattern != null) {
            s.setDataFormat(book.createDataFormat().getFormat(key.format().pattern));
        }
        boolean card = key.look() == Look.CARD_LABEL || key.look() == Look.CARD_VALUE;
        if (key.look() == Look.HEAD_RIGHT) {
            s.setAlignment(HorizontalAlignment.RIGHT);
        } else if (key.format() == Format.CENTER) {
            s.setAlignment(HorizontalAlignment.CENTER);
        } else if (card || key.format() == Format.DATE || key.look() == Look.TITLE || key.look() == Look.SUBTITLE) {
            s.setAlignment(HorizontalAlignment.LEFT);
        }
        s.setFont(f);
        return s;
    }

    /** The navy band of a page: a title over a subtitle. */
    static void banner(XSSFSheet sheet, XlsxStyles styles, String title, String subtitle, int columns) {
        String[] texts = {title, subtitle};
        for (int r = 0; r < 2; r++) {
            Row row = sheet.createRow(r);
            row.setHeightInPoints(r == 0 ? 34 : 20);
            for (int i = 0; i < columns; i++) {
                Cell c = row.createCell(i);
                c.setCellStyle(styles.style(r == 0 ? Look.TITLE : Look.SUBTITLE, Format.GENERAL));
                if (i == 0) {
                    c.setCellValue(SafeText.text(texts[r]));
                }
            }
        }
    }

    private static void fill(XSSFCellStyle s, String hex) {
        s.setFillForegroundColor(color(hex));
        s.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    }

    static byte[] rgb(String hex) {
        return HexFormat.of().parseHex(hex);
    }

    static XSSFColor color(String hex) {
        return new XSSFColor(rgb(hex), null);
    }
}
