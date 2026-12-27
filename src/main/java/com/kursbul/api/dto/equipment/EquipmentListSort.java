package com.kursbul.api.dto.equipment;

/** The fixed sort whitelist of the equipment list (doc 34). {@code sort} left out is {@link #NAME_ASC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum EquipmentListSort {
    /** By the name key (Turkish letters folded), A to Z. */
    NAME_ASC,
    /** The same, Z to A. */
    NAME_DESC,
    /** The smallest {@code totalQuantity} first, then by name. */
    TOTAL_ASC,
    /** The largest {@code totalQuantity} first, then by name. */
    TOTAL_DESC
}
