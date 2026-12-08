package com.kursbul.api.controller.equipment;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.service.equipment.EquipmentExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The equipment Excel (doc 34, doc 24 style). No {@code produces} on purpose (it would turn a JSON error into a 406). */
@Tag(name = "Exports (provider)", description = "Excel and PDF downloads for a provider")
@RestController
@RequestMapping("/api/v1/providers/{providerId}/equipment")
public class EquipmentExportController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final EquipmentExportService export;

    public EquipmentExportController(EquipmentExportService export) {
        this.export = export;
    }

    @Operation(summary = "The equipment as .xlsx: who holds what (sheet Öğrencilerde), the stock list (Stok) and the KVKK note (Bilgi). acknowledgeKvkk=true is required; needs EXPORT_EXCEL; 30 exports an hour per account")
    @GetMapping("/export")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> export(@PathVariable UUID providerId, @RequestParam(defaultValue = "false") boolean acknowledgeKvkk) {
        ExportFile file = export.export(providerId, acknowledgeKvkk);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }
}
