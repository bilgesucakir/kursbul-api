package com.kursbul.api.dto.equipment;

/** The fixed sort whitelist of the kurum's loan list (doc 34). {@code sort} left out is {@link #GIVEN_DESC}; any other value is 400 {@code INVALID_REQUEST}. */
public enum EquipmentLoanSort {
    /** The latest {@code givenOn} first. */
    GIVEN_DESC,
    GIVEN_ASC,
    /** The nearest {@code expectedBackOn} first; loans without one come last in both directions. */
    EXPECTED_ASC,
    EXPECTED_DESC,
    /** By item name (Turkish letters folded), A to Z. */
    ITEM_ASC,
    ITEM_DESC,
    /** By student name (Turkish letters folded), A to Z. */
    STUDENT_ASC,
    STUDENT_DESC,
    /** By the given quantity. */
    QUANTITY_ASC,
    QUANTITY_DESC
}
