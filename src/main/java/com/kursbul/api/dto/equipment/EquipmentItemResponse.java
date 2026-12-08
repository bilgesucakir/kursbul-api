package com.kursbul.api.dto.equipment;

import java.time.Instant;
import java.util.UUID;

/** An equipment type with its numbers: {@code totalQuantity} (Toplam), {@code outQuantity} (Öğrencilerde: out on returnable loans) and {@code availableQuantity} (Depoda). */
public record EquipmentItemResponse(UUID id, String name, String note, int totalQuantity, int outQuantity, int availableQuantity, Integer version,
                                    Instant createdAt, Instant updatedAt) {
}
