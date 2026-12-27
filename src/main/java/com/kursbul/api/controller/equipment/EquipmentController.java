package com.kursbul.api.controller.equipment;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.equipment.EquipmentAdjustRequest;
import com.kursbul.api.dto.equipment.EquipmentChangeResponse;
import com.kursbul.api.dto.equipment.EquipmentCreateRequest;
import com.kursbul.api.dto.equipment.EquipmentHistoryEntry;
import com.kursbul.api.dto.equipment.EquipmentIncreaseRequest;
import com.kursbul.api.dto.equipment.EquipmentItemResponse;
import com.kursbul.api.dto.equipment.EquipmentListSort;
import com.kursbul.api.dto.equipment.EquipmentUpdateRequest;
import com.kursbul.api.service.equipment.EquipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The equipment types of a provider and their stock (doc 34). OWNER and STAFF of the provider only: an admin gets 403 as well, and any other account
 * gets 403 also for ids that do not exist. Another provider's item under your own provider id is a 404. The writes need the entitlement
 * {@code EQUIPMENT}; the reads stay open after a downgrade.
 */
@Tag(name = "Equipment (provider)", description = "Malzeme takibi: types, stock changes, history (doc 34)")
@RestController
@RequestMapping(path = "/api/v1/providers/{providerId}/equipment", produces = MediaType.APPLICATION_JSON_VALUE)
public class EquipmentController {

    private static final String MEMBER = "@access.isProviderMember(#providerId)";

    private final EquipmentService equipment;

    public EquipmentController(EquipmentService equipment) {
        this.equipment = equipment;
    }

    @Operation(summary = "The equipment types with totalQuantity (Toplam), outQuantity (Öğrencilerde) and availableQuantity (Depoda). q = name search (Turkish-aware); sort NAME_ASC (default) / NAME_DESC / TOTAL_ASC / TOTAL_DESC, else 400; page, size up to 200")
    @GetMapping
    @PreAuthorize(MEMBER)
    public PageResponse<EquipmentItemResponse> list(@PathVariable UUID providerId, @RequestParam(required = false) @Size(max = 100) String q,
                                                    @RequestParam(required = false) EquipmentListSort sort,
                                                    @RequestParam(defaultValue = "0") @Min(0) int page,
                                                    @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return equipment.list(providerId, q, sort, page, size);
    }

    @Operation(summary = "\"Malzeme ekle\": a new type with its first quantity. 409 EQUIPMENT_ALREADY_EXISTS (details.existing = id, name, totalQuantity of the existing item: offer \"Adet artır\"). Needs EQUIPMENT")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(MEMBER)
    public EquipmentItemResponse create(@PathVariable UUID providerId, @Valid @RequestBody EquipmentCreateRequest request) {
        return equipment.create(providerId, request);
    }

    @Operation(summary = "One type with its numbers and version")
    @GetMapping("/{itemId}")
    @PreAuthorize(MEMBER)
    public EquipmentItemResponse get(@PathVariable UUID providerId, @PathVariable UUID itemId) {
        return equipment.get(providerId, itemId);
    }

    @Operation(summary = "Edit name and note (needs the version; 409 STALE_VERSION). A name that matches another type is 409 EQUIPMENT_ALREADY_EXISTS. Needs EQUIPMENT")
    @PutMapping(path = "/{itemId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentItemResponse update(@PathVariable UUID providerId, @PathVariable UUID itemId, @Valid @RequestBody EquipmentUpdateRequest request) {
        return equipment.update(providerId, itemId, request);
    }

    @Operation(summary = "Delete a type that was never given out (else 409 EQUIPMENT_HAS_LOANS). Needs EQUIPMENT")
    @DeleteMapping("/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(MEMBER)
    public void delete(@PathVariable UUID providerId, @PathVariable UUID itemId) {
        equipment.delete(providerId, itemId);
    }

    @Operation(summary = "\"Adet artır\": add pieces (reason PURCHASED). Answers the old and new total. Needs EQUIPMENT")
    @PostMapping(path = "/{itemId}/increase", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentChangeResponse increase(@PathVariable UUID providerId, @PathVariable UUID itemId, @Valid @RequestBody EquipmentIncreaseRequest request) {
        return equipment.increase(providerId, itemId, request);
    }

    @Operation(summary = "A stock change with a reason: LOST or DAMAGED (negative delta), COUNT_CORRECTION (either way). 409 EQUIPMENT_BELOW_OUT when the total would go below what is out on loan. Needs EQUIPMENT")
    @PostMapping(path = "/{itemId}/adjustments", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize(MEMBER)
    public EquipmentChangeResponse adjust(@PathVariable UUID providerId, @PathVariable UUID itemId, @Valid @RequestBody EquipmentAdjustRequest request) {
        return equipment.adjust(providerId, itemId, request);
    }

    @Operation(summary = "The history of a type: loans and stock changes, newest first (type LOAN or ADJUSTMENT). page x size may not pass 10 000")
    @GetMapping("/{itemId}/history")
    @PreAuthorize(MEMBER)
    public PageResponse<EquipmentHistoryEntry> history(@PathVariable UUID providerId, @PathVariable UUID itemId,
                                                       @RequestParam(defaultValue = "0") @Min(0) int page,
                                                       @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return equipment.history(providerId, itemId, page, size);
    }
}
