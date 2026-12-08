package com.kursbul.api.dto.equipment;

import java.util.UUID;

/** The item that already has the name (in the {@code details.existing} of the 409 {@code EQUIPMENT_ALREADY_EXISTS}), so the screen can offer "Adet artır". */
public record EquipmentExistingItem(UUID id, String name, int totalQuantity) {
}
