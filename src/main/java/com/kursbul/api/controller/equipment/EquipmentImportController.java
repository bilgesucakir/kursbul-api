package com.kursbul.api.controller.equipment;

import com.kursbul.api.dto.equipment.EquipmentCheckResponse;
import com.kursbul.api.dto.equipment.EquipmentConfirmRequest;
import com.kursbul.api.dto.equipment.EquipmentConfirmResponse;
import com.kursbul.api.dto.export.ExportFile;
import com.kursbul.api.service.equipment.EquipmentImportService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.Locale;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * The Malzeme upload from Excel / CSV (doc 34 section 5): the template, the check and the confirm. OWNER and STAFF of the provider only. The check and
 * the confirm need the entitlement {@code EQUIPMENT}; the template does not. The language of the template headings and of the row messages is the
 * {@code lang} parameter ({@code tr} default, {@code en}), else the first tag of {@code Accept-Language}.
 */
@Tag(name = "Equipment (provider)", description = "Malzeme takibi: types, stock changes, history (doc 34)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/equipment/import", produces = MediaType.APPLICATION_JSON_VALUE)
public class EquipmentImportController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final EquipmentImportService imports;

    public EquipmentImportController(EquipmentImportService imports) {
        this.imports = imports;
    }

    @Operation(summary = "The template as .xlsx (headings, an example row, a sheet \"Açıklama\") or .csv. format = xlsx (default) or csv; lang = tr (default) or en, else Accept-Language")
    @GetMapping("/template")
    @PreAuthorize(MEMBER)
    public ResponseEntity<byte[]> template(@PathVariable UUID providerId, @RequestParam(defaultValue = "xlsx") String format,
                                           @RequestParam(required = false) String lang,
                                           @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        boolean xlsx = !"csv".equalsIgnoreCase(format);
        ExportFile file = imports.template(providerId, xlsx, english(lang, acceptLanguage));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.fileName()).build().toString())
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }

    @Operation(summary = "Check an .xlsx or .csv (multipart field \"file\", at most 1 MB and 500 rows). Saves nothing and stores nothing. Answers row by row (NEW, EXISTS, ERROR), the summary and the checkToken. Needs EQUIPMENT; 429 after the hourly upload limit of the provider")
    @PostMapping(path = "/check", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentCheckResponse check(@PathVariable UUID providerId, @RequestPart("file") MultipartFile file, @RequestParam(required = false) String lang,
                                        @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return imports.check(providerId, file, english(lang, acceptLanguage));
    }

    @Operation(summary = "Confirm: the rows of the check (rows the kurum skips have skip = true) and the checkToken. One transaction. 409 EQUIPMENT_STOCK_CHANGED with details.check (a fresh summary and token) when the stock of a type changed since the check. Needs EQUIPMENT")
    @PostMapping(path = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentConfirmResponse confirm(@PathVariable UUID providerId, @Valid @RequestBody EquipmentConfirmRequest request,
                                            @RequestParam(required = false) String lang,
                                            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        return imports.confirm(providerId, request, english(lang, acceptLanguage));
    }

    /** {@code lang=en} is English; another {@code lang} is Turkish; without {@code lang} the first tag of Accept-Language decides (en = English). */
    static boolean english(String lang, String acceptLanguage) {
        if (lang != null && !lang.isBlank()) {
            return "en".equalsIgnoreCase(lang.trim());
        }
        if (acceptLanguage == null) {
            return false;
        }
        String first = acceptLanguage.split(",")[0].trim().toLowerCase(Locale.ROOT);
        return first.equals("en") || first.startsWith("en-");
    }
}
