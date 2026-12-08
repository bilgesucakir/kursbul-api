package com.kursbul.api.dto.equipment;

/** The answer of a take-back: the loan and the item as they are now. */
public record EquipmentReturnResponse(EquipmentLoanResponse loan, EquipmentItemResponse item) {
}
