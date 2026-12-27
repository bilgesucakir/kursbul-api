package com.kursbul.api.service.equipment;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.equipment.EquipmentAdjustRequest;
import com.kursbul.api.dto.equipment.EquipmentChangeResponse;
import com.kursbul.api.dto.equipment.EquipmentCreateRequest;
import com.kursbul.api.dto.equipment.EquipmentHistoryEntry;
import com.kursbul.api.dto.equipment.EquipmentIncreaseRequest;
import com.kursbul.api.dto.equipment.EquipmentItemResponse;
import com.kursbul.api.dto.equipment.EquipmentListSort;
import com.kursbul.api.dto.equipment.EquipmentUpdateRequest;
import java.util.UUID;

/**
 * Equipment types and their stock (doc 34). Callers are the OWNER or STAFF of the provider (checked by the controller); every item is looked up
 * together with the provider id of the path. The writes need the entitlement {@code EQUIPMENT}, the reads never do.
 */
public interface EquipmentService {

    /** The items with total, out and available, by name; {@code q} is a name search (Turkish-aware). */
    PageResponse<EquipmentItemResponse> list(UUID providerId, String q, EquipmentListSort sort, int page, int size);

    EquipmentItemResponse get(UUID providerId, UUID itemId);

    /** "Malzeme ekle": 409 {@code EQUIPMENT_ALREADY_EXISTS} (with the existing item in the details) when the name key exists. */
    EquipmentItemResponse create(UUID providerId, EquipmentCreateRequest request);

    /** Name and note, with the version; the new name must keep the name key unique. */
    EquipmentItemResponse update(UUID providerId, UUID itemId, EquipmentUpdateRequest request);

    /** Only when nothing was ever given out (409 {@code EQUIPMENT_HAS_LOANS} otherwise). */
    void delete(UUID providerId, UUID itemId);

    /** "Adet artır": adds pieces with the reason PURCHASED. */
    EquipmentChangeResponse increase(UUID providerId, UUID itemId, EquipmentIncreaseRequest request);

    /** LOST, DAMAGED (decreases) or COUNT_CORRECTION (either way); never below what is out on loan. */
    EquipmentChangeResponse adjust(UUID providerId, UUID itemId, EquipmentAdjustRequest request);

    /** Loans and adjustments of the item, newest first. */
    PageResponse<EquipmentHistoryEntry> history(UUID providerId, UUID itemId, int page, int size);
}
