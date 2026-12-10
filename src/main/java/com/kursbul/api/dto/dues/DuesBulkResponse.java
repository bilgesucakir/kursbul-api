package com.kursbul.api.dto.dues;

import com.kursbul.api.entity.dues.enums.DuesSkipReason;
import java.util.List;
import java.util.UUID;

/** The result of a bulk record: the records made and the students that were skipped with their {@link DuesSkipReason} (now only {@code ALREADY_RECORDED}). */
public record DuesBulkResponse(List<DuesRecordResponse> records, List<Skipped> skipped) {

    /** A student that got no new record. */
    public record Skipped(UUID studentId, String firstName, String lastName, DuesSkipReason reason) {
    }
}
