package com.kursbul.api.util.equipment;

/** The row messages of the upload check, in Turkish (default) or English: "Satır 7: Adet bir sayı değil." (doc 34). Fixed texts, no cell content in them. */
public final class EquipmentImportMessages {

    private EquipmentImportMessages() {
    }

    public static String row(String code, int line, boolean english) {
        return (english ? "Line " : "Satır ") + line + ": " + text(code, english);
    }

    private static String text(String code, boolean en) {
        return switch (code) {
            case "NAME_REQUIRED" -> en ? "Item type is empty." : "Malzeme tipi boş.";
            case "NAME_TOO_LONG" -> en ? "Item type has more than 100 characters." : "Malzeme tipi en çok 100 karakter olabilir.";
            case "NAME_INVALID" -> en ? "Item type has a character that is not allowed." : "Malzeme tipinde geçersiz karakter var.";
            case "NOTE_TOO_LONG" -> en ? "Note has more than 500 characters." : "Not en çok 500 karakter olabilir.";
            case "NOTE_INVALID" -> en ? "Note has a character that is not allowed." : "Notta geçersiz karakter var.";
            case "QUANTITY_REQUIRED" -> en ? "Quantity is empty." : "Adet boş.";
            case "QUANTITY_NOT_A_NUMBER" -> en ? "Quantity is not a number." : "Adet bir sayı değil.";
            case "QUANTITY_NOT_INTEGER" -> en ? "Quantity must be a whole number (no thousands separator)." : "Adet tam sayı olmalı (binlik ayırıcı kullanmayın).";
            case "QUANTITY_NEGATIVE" -> en ? "Quantity must be 0 or more." : "Adet 0 veya daha büyük olmalı.";
            case "QUANTITY_TOO_LARGE" -> en ? "Quantity is too large (1,000,000 at most)." : "Adet çok büyük (en çok 1.000.000).";
            case "TOTAL_TOO_LARGE" -> en ? "The total in stock would be too large (10,000,000 at most)." : "Stoktaki toplam çok büyük olurdu (en çok 10.000.000).";
            default -> en ? "The row is not valid." : "Satır geçerli değil.";
        };
    }
}
