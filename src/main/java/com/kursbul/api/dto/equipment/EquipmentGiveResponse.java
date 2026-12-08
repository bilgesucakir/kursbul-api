package com.kursbul.api.dto.equipment;

import java.util.List;

/** The answer of a give-out: the loans that were made (in the order of the request, or by name for a whole course) and the item as it is now. */
public record EquipmentGiveResponse(List<EquipmentLoanResponse> loans, EquipmentItemResponse item) {
}
