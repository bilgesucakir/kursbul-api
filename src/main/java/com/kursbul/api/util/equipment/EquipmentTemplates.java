package com.kursbul.api.util.equipment;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.util.export.XlsxSheet;
import com.kursbul.api.util.export.XlsxStyles;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * The downloadable templates of the Malzeme upload (doc 34 section 5, doc 29 section 6): an {@code .xlsx} (the sheet with the headings and one example row,
 * a second sheet that explains the columns) and a {@code .csv} (UTF-8 with a byte order mark; {@code ;} in the Turkish template so Turkish Excel opens
 * it in columns, {@code ,} in the English one). Headings in Turkish or in English.
 */
public final class EquipmentTemplates {

    public static final String CSV_TYPE = "text/csv; charset=UTF-8";

    private EquipmentTemplates() {
    }

    public static ExportFile xlsx(boolean english) {
        try (XSSFWorkbook book = new XSSFWorkbook()) {
            XlsxStyles styles = XlsxStyles.of(book);
            XlsxSheet data = new XlsxSheet(book, english ? "Items" : "Malzeme", styles);
            if (english) {
                data.header("Item type", "Quantity", "Note").freeze().row("Training bag", 50, "Black, with logo");
            } else {
                data.header("Malzeme tipi", "Adet", "Not").freeze().row("Antrenman çantası", 50, "Siyah, logolu");
            }
            data.finish();

            XlsxSheet help = new XlsxSheet(book, english ? "Notes" : "Açıklama", styles);
            if (english) {
                help.header("Column", "Required", "Format", "Example")
                        .row("Item type", "Yes", "Text, at most 100 characters", "Training bag")
                        .row("Quantity", "Yes", "Whole number, 0 or more", 50)
                        .row("Note", "No", "Text, at most 500 characters", "Black, with logo")
                        .blank().title("Rules")
                        .row("Row 1 holds the headings. Do not change them.")
                        .row("Row 2 is an example. Replace or delete it before you upload.")
                        .row("At most 500 rows and 1 MB. Only the first sheet is read; formulas are not calculated.")
                        .row("A type that exists already gets its quantity added to the stock. Upper and lower case do not matter (Turkish aware); \"Training bag\" and \"Training bags\" are two types.")
                        .row("The same type in several rows is added up into one row.");
            } else {
                help.header("Sütun", "Zorunlu", "Biçim", "Örnek")
                        .row("Malzeme tipi", "Evet", "Metin, en çok 100 karakter", "Antrenman çantası")
                        .row("Adet", "Evet", "Tam sayı, 0 veya üstü", 50)
                        .row("Not", "Hayır", "Metin, en çok 500 karakter", "Siyah, logolu")
                        .blank().title("Kurallar")
                        .row("1. satır başlıklardır, değiştirmeyin.")
                        .row("2. satır örnektir. Yüklemeden önce üzerine yazın veya silin.")
                        .row("En çok 500 satır ve 1 MB. Yalnızca ilk sayfa okunur; formüller hesaplanmaz.")
                        .row("Daha önce eklenmiş bir malzeme tipinin adedi stoğa eklenir. Büyük ve küçük harf fark etmez (Türkçe kurallarıyla); \"Antrenman çantası\" ile \"Antrenman çantaları\" iki ayrı tiptir.")
                        .row("Aynı malzeme tipi birkaç satırda varsa adetler toplanıp tek satır olur.");
            }
            help.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            book.write(out);
            return new ExportFile(out.toByteArray(), english ? "kursbul-equipment-template.xlsx" : "kursbul-malzeme-sablonu.xlsx", ExportFile.XLSX);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static ExportFile csv(boolean english) {
        String text = english
                ? "Item type,Quantity,Note\r\nTraining bag,50,\"Black, with logo\"\r\n"
                : "Malzeme tipi;Adet;Not\r\nAntrenman çantası;50;\"Siyah, logolu\"\r\n";
        byte[] body = ("﻿" + text).getBytes(StandardCharsets.UTF_8);
        return new ExportFile(body, english ? "kursbul-equipment-template.csv" : "kursbul-malzeme-sablonu.csv", CSV_TYPE);
    }
}
