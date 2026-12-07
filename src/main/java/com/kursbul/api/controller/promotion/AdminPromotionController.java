package com.kursbul.api.controller.promotion;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.promotion.AdminPromotionResponse;
import com.kursbul.api.dto.promotion.PromotionRequest;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import com.kursbul.api.service.promotion.AdminPromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** Admin CRUD of sponsor promotions (doc 28, doc 23). Admins only (role read from the database); every change is logged. */
@Tag(name = "Admin: promotions", description = "Create, change, end and delete sponsor promotions (Kampanyalar)")
@RestController
@RequestMapping(path = "/api/v1/admin/promotions", produces = MediaType.APPLICATION_JSON_VALUE)
@PreAuthorize("@access.isAdmin()")
public class AdminPromotionController {

    private final AdminPromotionService promotions;

    public AdminPromotionController(AdminPromotionService promotions) {
        this.promotions = promotions;
    }

    @Operation(summary = "All promotions in the page order, optionally one status (DRAFT, ACTIVE, ENDED). Page, size up to 100")
    @GetMapping
    public PageResponse<AdminPromotionResponse> list(@RequestParam(required = false) PromotionStatus status,
                                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return promotions.list(status, page, size);
    }

    @Operation(summary = "One promotion with both languages and its version. 404 PROMOTION_NOT_FOUND")
    @GetMapping("/{promotionId}")
    public AdminPromotionResponse get(@PathVariable UUID promotionId) {
        return promotions.get(promotionId);
    }

    @Operation(summary = "Create a promotion (DRAFT unless status ACTIVE). 400 VALIDATION_FAILED, INVALID_URL, INVALID_PROMOTION_PERIOD, PROMOTION_STATUS_INVALID")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AdminPromotionResponse create(@Valid @RequestBody PromotionRequest request) {
        return promotions.create(request);
    }

    @Operation(summary = "Replace a promotion; the version is required (400 VERSION_REQUIRED, 409 STALE_VERSION). 409 PROMOTION_ENDED for an ended one")
    @PutMapping(path = "/{promotionId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AdminPromotionResponse update(@PathVariable UUID promotionId, @Valid @RequestBody PromotionRequest request) {
        return promotions.update(promotionId, request);
    }

    @Operation(summary = "End an active promotion now (it is hidden and cannot be changed again). 409 PROMOTION_NOT_ACTIVE")
    @PostMapping("/{promotionId}/end")
    public AdminPromotionResponse end(@PathVariable UUID promotionId) {
        return promotions.end(promotionId);
    }

    @Operation(summary = "Delete a draft (204). 409 PROMOTION_NOT_DRAFT for an active or ended one")
    @DeleteMapping("/{promotionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID promotionId) {
        promotions.delete(promotionId);
    }
}
