package com.kursbul.api.dto.equipment;

/** The answer of an increase or an adjustment: the total before and after, and the item as it is now. */
public record EquipmentChangeResponse(int oldTotal, int newTotal, EquipmentItemResponse item) {
}
