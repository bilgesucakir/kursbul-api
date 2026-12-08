package com.kursbul.api.entity.dues.enums;

/** A dues record (doc 33): RECORDED, or CANCELLED with a reason (never deleted; a cancelled record stays visible and does not count as paid). */
public enum DuesStatus {
    RECORDED,
    CANCELLED
}
