package com.kursbul.api.mapper.promotion;

import com.kursbul.api.dto.promotion.AdminPromotionResponse;
import com.kursbul.api.dto.promotion.PromotionResponse;
import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.promotion.PromotionEntity;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import java.time.Instant;
import org.springframework.stereotype.Component;

/** Entity to answer for promotions (never the entity itself). */
@Component
public class PromotionViews {

    public PromotionResponse forUser(PromotionEntity p, AccountLanguage language) {
        boolean en = language == AccountLanguage.EN;
        String body = en ? p.getBodyEn() : p.getBodyTr();
        return new PromotionResponse(p.getId(), p.getSponsorName(), en ? p.getTitleEn() : p.getTitleTr(), body, p.getCode(), p.getUrl(), p.getEndsAt());
    }

    public AdminPromotionResponse forAdmin(PromotionEntity p, Instant now) {
        boolean shown = p.getStatus() == PromotionStatus.ACTIVE && !p.getStartsAt().isAfter(now) && p.getEndsAt().isAfter(now);
        return new AdminPromotionResponse(p.getId(), p.getVersion(), p.getSponsorName(), p.getTitleTr(), p.getTitleEn(), p.getBodyTr(), p.getBodyEn(),
                p.getCode(), p.getUrl(), p.getStartsAt(), p.getEndsAt(), p.getStatus(), p.getSortOrder(), shown, p.getCreatedBy(), p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
