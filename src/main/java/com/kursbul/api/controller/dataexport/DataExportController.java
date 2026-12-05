package com.kursbul.api.controller.dataexport;

import com.kursbul.api.dto.dataexport.DataExportResponse;
import com.kursbul.api.service.dataexport.DataExportService;
import com.kursbul.api.util.StatsDays;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Clock;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * "Download my data" (doc 17). Self only: an admin gets 403 as well (an admin never exports someone else's data through this
 * route). The answer is a JSON file: {@code attachment} disposition, ASCII file name {@code kursbul-verilerim-YYYY-MM-DD.json}
 * (the date in Europe/Istanbul), never cached. Errors are the usual JSON bodies.
 */
@Tag(name = "Accounts", description = "Download my data")
@RestController
@RequestMapping("/api/v1/accounts/{accountId}/data-export")
public class DataExportController {

    private final DataExportService service;
    private final Clock clock;

    public DataExportController(DataExportService service, Clock clock) {
        this.service = service;
        this.clock = clock;
    }

    @Operation(summary = "Download everything Kursbul holds about my account as one JSON file (support-needs text decrypted; no password hash, tokens or codes). 5 a day per account")
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("@access.isSelf(#accountId)")
    public ResponseEntity<DataExportResponse> export(@PathVariable UUID accountId) {
        DataExportResponse body = service.export(accountId);
        String fileName = "kursbul-verilerim-" + LocalDate.now(clock.withZone(StatsDays.ZONE)) + ".json";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(fileName).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(body);
    }
}
