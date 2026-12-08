package com.kursbul.api.dto.equipment;

/** Which loans a list shows: ALL, OPEN (returnable and not all back: held now) or CLOSED (given for good, or all back: before). */
public enum LoanStatusFilter {
    ALL,
    OPEN,
    CLOSED
}
