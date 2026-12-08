package com.kursbul.api.service.equipment;

import com.kursbul.api.dto.export.ExportFile;
import java.util.UUID;

/** The equipment Excel (doc 34, doc 24 style): who holds what and the stock list. */
public interface EquipmentExportService {

    /** {@code acknowledged} must be true (the file has student names): 400 {@code KVKK_ACKNOWLEDGEMENT_REQUIRED}. Needs {@code EXPORT_EXCEL}, not {@code EQUIPMENT}. */
    ExportFile export(UUID providerId, boolean acknowledged);
}
