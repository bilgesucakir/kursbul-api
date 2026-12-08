package com.kursbul.api.util.equipment;

import com.kursbul.api.exception.ApiException;
import com.kursbul.api.util.Text;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * Turns an uploaded Malzeme file ({@code .xlsx} or {@code .csv}) into raw rows, or into a clear 400 (doc 34 section 5). Order of the checks: the size
 * (before anything is parsed), the extension, the content (the zip magic bytes for {@code .xlsx}, no zip and no binary for {@code .csv}), the reading,
 * the headings, then the row count. The file is never written anywhere.
 */
public final class EquipmentFileReader {

    /** The most bytes of an uploaded file (1 MB). */
    public static final long MAX_BYTES = 1024 * 1024;
    /** The most data rows (below the heading row) of a file. */
    public static final int MAX_DATA_ROWS = 500;

    private static final Set<String> NAME_HEADINGS = Set.of("malzeme tipi", "item type");
    private static final Set<String> QUANTITY_HEADINGS = Set.of("adet", "quantity");
    private static final Set<String> NOTE_HEADINGS = Set.of("not", "note");

    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};
    private static final byte[] OLE_MAGIC = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    private EquipmentFileReader() {
    }

    /** One data row as it stands in the file (nothing checked yet). */
    public record RawRow(int line, String name, String quantity, String note) {
    }

    /** Reads the file. {@code fileName} is the name the client sent (only its extension counts); {@code size} is the size the container reported. */
    public static List<RawRow> read(String fileName, long size, byte[] bytes) {
        if (size > MAX_BYTES || bytes.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "EQUIPMENT_FILE_TOO_LARGE", "The file is too big. The most is 1 MB.");
        }
        String ext = extension(fileName);
        CsvReader.Result table;
        switch (ext) {
            case "xlsx" -> {
                if (!startsWith(bytes, ZIP_MAGIC)) {
                    throw typeInvalid();
                }
                try {
                    table = XlsxSheetReader.read(bytes, MAX_DATA_ROWS + 1);
                } catch (XlsxSheetReader.UnreadableWorkbookException e) {
                    throw unreadable();
                }
            }
            case "csv", "txt" -> {
                if (startsWith(bytes, ZIP_MAGIC) || startsWith(bytes, OLE_MAGIC) || hasNul(bytes)) {
                    throw typeInvalid();
                }
                try {
                    table = CsvReader.read(decode(bytes), MAX_DATA_ROWS + 1);
                } catch (CsvReader.MalformedCsvException e) {
                    throw unreadable();
                }
            }
            default -> throw typeInvalid();
        }
        return rows(table);
    }

    private static List<RawRow> rows(CsvReader.Result table) {
        if (table.rows().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_FILE_EMPTY", "The file has no rows. Fill in the template and upload it again.");
        }
        SheetRow heading = table.rows().get(0);
        int name = -1;
        int quantity = -1;
        int note = -1;
        for (int i = 0; i < heading.cells().size(); i++) {
            String h = headingKey(heading.cells().get(i));
            if (name < 0 && NAME_HEADINGS.contains(h)) {
                name = i;
            } else if (quantity < 0 && QUANTITY_HEADINGS.contains(h)) {
                quantity = i;
            } else if (note < 0 && NOTE_HEADINGS.contains(h)) {
                note = i;
            }
        }
        if (name < 0 || quantity < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_HEADINGS_INVALID",
                    "The first row must hold the headings \"Malzeme tipi\", \"Adet\" and (optional) \"Not\". Download the template and use it.");
        }
        if (table.rows().size() == 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_FILE_EMPTY", "The file has only the headings and no rows. Fill in the template and upload it again.");
        }
        if (table.truncated() || table.rows().size() - 1 > MAX_DATA_ROWS) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_TOO_MANY_ROWS", "The file has more than " + MAX_DATA_ROWS + " rows. Split it into several files.");
        }
        List<RawRow> out = new ArrayList<>();
        for (int i = 1; i < table.rows().size(); i++) {
            SheetRow r = table.rows().get(i);
            out.add(new RawRow(r.line(), r.cell(name), r.cell(quantity), r.cell(note)));
        }
        return out;
    }

    /** A heading compared the Turkish-aware, case-insensitive way, with the spaces squeezed. */
    static String headingKey(String raw) {
        return raw == null ? "" : Text.fold(Text.normalizeName(raw));
    }

    /**
     * UTF-8 (a byte order mark is allowed). Turkish Excel saves a "CSV" in the Windows Turkish code page, so a file that is not valid UTF-8 is read
     * as windows-1254 instead of being refused.
     */
    static String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, Charset.forName("windows-1254"));
        }
    }

    private static String extension(String fileName) {
        if (fileName == null) {
            return "";
        }
        int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        String base = fileName.substring(slash + 1);
        int dot = base.lastIndexOf('.');
        return dot < 0 ? "" : base.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static boolean startsWith(byte[] bytes, byte[] magic) {
        if (bytes.length < magic.length) {
            return false;
        }
        for (int i = 0; i < magic.length; i++) {
            if (bytes[i] != magic[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasNul(byte[] bytes) {
        for (byte b : bytes) {
            if (b == 0) {
                return true;
            }
        }
        return false;
    }

    private static ApiException typeInvalid() {
        return new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_FILE_TYPE_INVALID", "Only .xlsx and .csv files are accepted, and the content must match the file type.");
    }

    private static ApiException unreadable() {
        return new ApiException(HttpStatus.BAD_REQUEST, "EQUIPMENT_FILE_UNREADABLE", "The file could not be read. Download the template and use it.");
    }
}
