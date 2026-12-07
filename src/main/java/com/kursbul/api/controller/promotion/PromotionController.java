package com.kursbul.api.controller.promotion;

import com.kursbul.api.dto.promotion.PromotionResponse;
import com.kursbul.api.service.promotion.PromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Kampanyalar: the sponsor promotions shown now (doc 28). Any signed-in account; the answer is the same for everyone but the language. */
@Tag(name = "Promotions", description = "Kampanyalar: sponsor offers for Kursbul users")
@RestController
@RequestMapping(path = "/api/v1/promotions", produces = MediaType.APPLICATION_JSON_VALUE)
public class PromotionController {

    private final PromotionService promotions;

    public PromotionController(PromotionService promotions) {
        this.promotions = promotions;
    }

    @Operation(summary = "The promotions shown now (active, between their dates), title and conditions in my language, in the page order. 401 without a token")
    @GetMapping
    public List<PromotionResponse> list() {
        return promotions.listShown();
    }
}
