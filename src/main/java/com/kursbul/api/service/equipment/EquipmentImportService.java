package com.kursbul.api.service.equipment;

import com.kursbul.api.dto.equipment.EquipmentCheckResponse;
import com.kursbul.api.dto.equipment.EquipmentConfirmRequest;
import com.kursbul.api.dto.equipment.EquipmentConfirmResponse;
import com.kursbul.api.dto.export.ExportFile;
import java.util.UUID;
import org.springframework.web.multipart.MultipartFile;

/**
 * The Malzeme upload from {@code .xlsx} or {@code .csv} (doc 34 section 5; plan in doc 29 section 6): the template, the check (nothing is saved, the file is
 * never stored) and the confirm (one transaction). OWNER and STAFF of the provider; the check and the confirm need the entitlement {@code EQUIPMENT}, the
 * template never does.
 */
public interface EquipmentImportService {

    /** The template: {@code xlsx} or {@code csv}, with Turkish or English headings. */
    ExportFile template(UUID providerId, boolean xlsx, boolean english);

    /** Reads the file and answers row by row plus the summary and the check token. Saves nothing. */
    EquipmentCheckResponse check(UUID providerId, MultipartFile file, boolean english);

    /** Saves the rows in one transaction, or 409 {@code EQUIPMENT_STOCK_CHANGED} with a fresh summary when the stock of a type changed since the check. */
    EquipmentConfirmResponse confirm(UUID providerId, EquipmentConfirmRequest request, boolean english);
}
