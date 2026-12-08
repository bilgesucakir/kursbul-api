package com.kursbul.api.dto.equipment;

/**
 * What the confirm saved, as counts (the screen writes the words: "3 malzeme tipi eklendi, 2 malzemenin adedi artırıldı"). {@code unchangedCount} are
 * rows of an existing type with quantity 0 (nothing to add). {@code addedQuantity} is the sum of all pieces added to the stock.
 */
public record EquipmentConfirmResponse(int createdCount, int increasedCount, int skippedCount, int unchangedCount, long addedQuantity) {
}
