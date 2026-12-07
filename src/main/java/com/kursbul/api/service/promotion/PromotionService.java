package com.kursbul.api.service.promotion;

import com.kursbul.api.dto.promotion.PromotionResponse;
import java.util.List;

/** The users' side of sponsor promotions, "Kampanyalar" (doc 28). */
public interface PromotionService {

    /** The promotions shown now (ACTIVE, between the dates) in the caller's language, in the page order. Any signed-in account. */
    List<PromotionResponse> listShown();
}
