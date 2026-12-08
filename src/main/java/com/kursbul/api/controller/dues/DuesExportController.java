package com.kursbul.api.controller.dues;

import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.service.dues.DuesExportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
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

/**
 * The aidat Excel (doc 33, doc 24 style) of a provider or of one course: OWNER and STAFF of the provider, a synchronous download with an attachment
 * disposition and an ASCII file name, never cached. No {@code produces} on purpose (it would turn a JSON error into a 406).
 */
@Tag(name = "Exports (provider)", description = "Excel and PDF downloads for a provider")
@RestController
@RequestMapping("/api/v1/providers/{providerId}")
public class DuesExportController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final DuesExportService export;

    public DuesExportController(DuesExportService export) {
        this.export = export;
    }

    @Operation(summary = "The aidat records of the whole provider paid in a date range as .xlsx (Dönem, Öğrenci, Kurs, Tutar, Farklı tutar, Ödeme tarihi, Not, Durum, İptal nedeni; cancelled records too). "
            + "from is required, to defaults to from, at most 366 days; acknowledgeKvkk=true is required; needs EXPORT_EXCEL; 30 exports an hour per account")
    @GetMapping("/dues/export")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> exportProvider(@PathVariable UUID providerId,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                                 @RequestParam(defaultValue = "false") boolean acknowledgeKvkk) {
        return file(export.export(providerId, null, from, to, acknowledgeKvkk));
    }

    @Operation(summary = "The same file for one course (the Kurs column has the one course)")
    @GetMapping("/courses/{courseId}/dues/export")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> exportCourse(@PathVariable UUID providerId, @PathVariable UUID courseId,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                               @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                               @RequestParam(defaultValue = "false") boolean acknowledgeKvkk) {
        return file(export.export(providerId, courseId, from, to, acknowledgeKvkk));
    }

    private static ResponseEntity<byte[]> file(ExportFile file) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }
}
