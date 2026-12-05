package com.kursbul.api.dto.tracking;

/** Which contact option a visitor tapped. Only validated and counted: the kind itself is not stored (doc 22). */
public enum ContactKind {
    PHONE,
    EMAIL,
    WEBSITE,
    SOCIAL
}
