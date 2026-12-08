package com.kursbul.api.entity.equipment.enums;

/**
 * Why the total quantity of an item changed (doc 34). The kurum picks PURCHASED (Satın alındı, +), LOST (Kayboldu, -), DAMAGED (Hasarlı, kullanılamaz, -)
 * and COUNT_CORRECTION (Sayım düzeltmesi, + or -); the server writes EXCEL_IMPORT (Excel'den yüklendi, +), GIVEN_AWAY (Geri alınmayacak give-out, -) and
 * LOST_ON_RETURN (a return marked KAYIP, -) by itself.
 */
public enum AdjustmentReason {
    PURCHASED,
    EXCEL_IMPORT,
    LOST,
    DAMAGED,
    COUNT_CORRECTION,
    GIVEN_AWAY,
    LOST_ON_RETURN
}
