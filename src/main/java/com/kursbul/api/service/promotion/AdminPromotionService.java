package com.kursbul.api.service.promotion;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.promotion.AdminPromotionResponse;
import com.kursbul.api.dto.promotion.PromotionRequest;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import java.util.UUID;

/** The admin's side of sponsor promotions (doc 28, doc 23). Every change writes its activity-log entry in the same transaction. */
public interface AdminPromotionService {

    PageResponse<AdminPromotionResponse> list(PromotionStatus status, int page, int size);

    /** 404 PROMOTION_NOT_FOUND. */
    AdminPromotionResponse get(UUID id);

    /** DRAFT unless the request says ACTIVE. Logs ADMIN_PROMOTION_CREATED. */
    AdminPromotionResponse create(PromotionRequest request);

    /** Full replace with the version (400 VERSION_REQUIRED, 409 STALE_VERSION); 409 PROMOTION_ENDED for an ended one. Logs ADMIN_PROMOTION_CHANGED. */
    AdminPromotionResponse update(UUID id, PromotionRequest request);

    /** ACTIVE to ENDED (409 PROMOTION_NOT_ACTIVE otherwise). Logs ADMIN_PROMOTION_ENDED. */
    AdminPromotionResponse end(UUID id);

    /** Drafts only (409 PROMOTION_NOT_DRAFT). Logs ADMIN_PROMOTION_DELETED. */
    void delete(UUID id);
}
