package com.kursbul.api.dto.equipment;

import com.kursbul.api.entity.equipment.enums.AdjustmentReason;
import com.kursbul.api.entity.equipment.enums.ReturnCondition;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One line of the history of an item, newest first. {@code type} is LOAN (a give-out, with its return state) or ADJUSTMENT (a stock change). The
 * fields of the other type are null.
 */
public record EquipmentHistoryEntry(String type, UUID id, Instant at, String byName, String note,
                                    // LOAN
                                    UUID studentId, String firstName, String lastName, Integer quantity, Boolean returnable, String status, LocalDate givenOn,
                                    LocalDate expectedBackOn, Integer returnedQuantity, Integer lostQuantity, Integer damagedQuantity, LocalDate returnedOn,
                                    ReturnCondition returnCondition,
                                    // ADJUSTMENT
                                    Integer delta, Integer totalAfter, AdjustmentReason reason, LocalDate adjustedOn, UUID loanId) {
}
