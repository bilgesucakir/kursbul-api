package com.kursbul.api.util.export;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/** The three cell styles of the exports: header, date, section title. */
public record XlsxStyles(CellStyle header, CellStyle date, CellStyle title) {

    public static XlsxStyles of(XSSFWorkbook book) {
        Font bold = book.createFont();
        bold.setBold(true);
        CellStyle header = book.createCellStyle();
        header.setFont(bold);
        header.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        header.setBorderBottom(BorderStyle.THIN);
        CellStyle date = book.createCellStyle();
        date.setDataFormat(book.getCreationHelper().createDataFormat().getFormat("dd.mm.yyyy"));
        CellStyle title = book.createCellStyle();
        title.setFont(bold);
        return new XlsxStyles(header, date, title);
    }
}
