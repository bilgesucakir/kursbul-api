package com.kursbul.api.util.equipment;

import java.util.List;

/** One non-blank row of an uploaded sheet: its line number (the row number in Excel, the record number in a CSV, the heading row is 1) and its cells as text. */
public record SheetRow(int line, List<String> cells) {

    /** The cell at {@code index} (0-based), or null when the row is shorter. */
    public String cell(int index) {
        return index >= 0 && index < cells.size() ? cells.get(index) : null;
    }
}
