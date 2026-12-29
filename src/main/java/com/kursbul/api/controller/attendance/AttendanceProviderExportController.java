package com.kursbul.api.controller.attendance;

import com.kursbul.api.dto.attendance.AttendanceCountResponse;
import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.service.attendance.AttendanceExportService;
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
 * The yoklama Excel of all courses of the kurum for a date range (doc 32, doc 24 style), optionally one course. OWNER and STAFF of the provider;
 * a synchronous download with an attachment disposition and an ASCII file name, never cached. No {@code produces} on purpose (it would turn a JSON
 * error into a 406).
 */
@Tag(name = "Exports (provider)", description = "Excel and PDF downloads for a provider")
@RestController
@RequestMapping("/api/v1/providers/{providerId}/attendance")
public class AttendanceProviderExportController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final AttendanceExportService export;

    public AttendanceProviderExportController(AttendanceExportService export) {
        this.export = export;
    }

    @Operation(summary = "How many yoklamas the kurum has over all its courses (0 = nothing to export; the apps then disable the download button)")
    @GetMapping(path = "/count", produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public AttendanceCountResponse count(@PathVariable UUID providerId) {
        return export.count(providerId);
    }

    @Operation(summary = "The yoklama of all courses of the kurum (optional courseId = one course) for a date range as .xlsx (Tarih, Saat, Kurs, Öğrenci, Durum, Not; one row per student per yoklama, "
            + "sorted by date-time, course, name). from is required, to defaults to from (one day), at most 366 days; acknowledgeKvkk=true is required (400 KVKK_ACKNOWLEDGEMENT_REQUIRED); "
            + "needs EXPORT_EXCEL; 30 exports an hour per account; 404 COURSE_NOT_FOUND for a foreign courseId")
    @GetMapping("/export")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> export(@PathVariable UUID providerId, @RequestParam(required = false) UUID courseId,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                         @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                         @RequestParam(defaultValue = "false") boolean acknowledgeKvkk) {
        ExportFile file = export.exportOfProvider(providerId, courseId, from, to, acknowledgeKvkk);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }
}
