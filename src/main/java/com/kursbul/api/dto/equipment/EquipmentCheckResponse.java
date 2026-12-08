package com.kursbul.api.dto.equipment;

import java.util.List;
import java.util.UUID;

/**
 * The answer of the upload check (nothing is saved): one entry per distinct Malzeme tipi of the file ({@code rows}), the summary the screen shows before
 * the kurum confirms, and the {@code checkToken} that goes back with the confirm (it fingerprints the stock of every type of the file, so a change in
 * between is noticed).
 *
 * <p>Rows of the same name (same match key) in the file are merged into one row with the summed quantity ({@code mergedLines} lists all their lines).
 * {@code rowCount} is the number of data rows read from the file before merging.
 */
public record EquipmentCheckResponse(String checkToken, int rowCount, List<Row> rows, Summary summary) {

    /** Row status: NEW (a type that does not exist yet), EXISTS (the quantity will be added to the stock) or ERROR (never imported). */
    public enum Status {
        NEW, EXISTS, ERROR
    }

    /**
     * One row. {@code line} is the line of the (first) row in the file. {@code currentTotal} and {@code newTotal} are set for EXISTS rows ({@code currentTotal}
     * null and {@code newTotal} = quantity for NEW). {@code errorCode} and {@code message} are set for ERROR rows (and the quantity may then be null).
     * {@code skipped} is true only in the fresh summary of a 409 (rows the kurum had switched to skip).
     */
    public record Row(int line, String name, Integer quantity, String note, Status status, UUID itemId, Integer currentTotal, Integer newTotal,
                      List<Integer> mergedLines, String errorCode, String message, boolean skipped) {
    }

    /** The plain-words summary of doc 29 section 6: what will be created, increased, skipped and left out. */
    public record Summary(int newCount, List<NewItem> newItems, int increaseCount, List<Increase> increases, int skippedCount, List<Skipped> skipped,
                          int errorCount, List<RowError> errors, int mergedCount, List<Merged> merged, boolean canConfirm) {
    }

    public record NewItem(int line, String name, int quantity) {
    }

    /** "Forma: 30 → 50": the type, the pieces added, the total now and after. */
    public record Increase(int line, UUID itemId, String name, int quantity, int currentTotal, int newTotal) {
    }

    public record Skipped(int line, String name) {
    }

    public record RowError(int line, String errorCode, String message) {
    }

    /** A name that was in the file more than once: the lines and the summed quantity. */
    public record Merged(String name, List<Integer> lines, int quantity) {
    }
}
