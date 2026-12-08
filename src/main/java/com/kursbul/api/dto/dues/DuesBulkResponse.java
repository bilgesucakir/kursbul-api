package com.kursbul.api.dto.dues;

import java.util.List;
import java.util.UUID;

/** The result of a bulk record: the records made and the students that were skipped (already recorded) with the reason {@code ALREADY_RECORDED}. */
public record DuesBulkResponse(List<DuesRecordResponse> records, List<Skipped> skipped) {

    /** A student that got no new record. */
    public record Skipped(UUID studentId, String firstName, String lastName, String reason) {
    }
}
