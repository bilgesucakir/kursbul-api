package com.kursbul.api.dto.equipment;

import com.kursbul.api.entity.equipment.enums.ReturnCondition;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * One give-out. {@code status}: OPEN (returnable and not all back), RETURNED (returnable and all back) or GIVEN_AWAY (not returnable).
 * {@code outstandingQuantity} is what the student still holds of a returnable loan; {@code overdue} is true for an open loan whose expected return day has passed.
 */
public record EquipmentLoanResponse(UUID id, UUID itemId, String itemName, UUID studentId, String firstName, String lastName, int quantity,
                                    boolean returnable, String status, LocalDate givenOn, LocalDate expectedBackOn, int returnedQuantity,
                                    int outstandingQuantity, int lostQuantity, int damagedQuantity, LocalDate returnedOn, ReturnCondition returnCondition,
                                    boolean overdue, String note, String recordedByName, String returnedByName, Instant createdAt, Instant updatedAt) {
}
