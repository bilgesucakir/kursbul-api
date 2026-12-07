package com.kursbul.api.service.promotion.impl;

import com.kursbul.api.dto.promotion.PromotionResponse;
import com.kursbul.api.entity.account.enums.AccountLanguage;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import com.kursbul.api.mapper.promotion.PromotionViews;
import com.kursbul.api.repository.account.AccountRepository;
import com.kursbul.api.repository.promotion.PromotionRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.promotion.PromotionService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Doc 28. The list is the same for everyone except the language; nothing about the caller is stored or logged. */
@Service
public class PromotionServiceImpl implements PromotionService {

    private final PromotionRepository promotions;
    private final AccountRepository accounts;
    private final PromotionViews views;
    private final Clock clock;

    public PromotionServiceImpl(PromotionRepository promotions, AccountRepository accounts, PromotionViews views, Clock clock) {
        this.promotions = promotions;
        this.accounts = accounts;
        this.views = views;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PromotionResponse> listShown() {
        AccountLanguage language = accounts.findById(Caller.accountId()).map(a -> a.getLanguage()).orElse(AccountLanguage.TR);
        return promotions.findShown(PromotionStatus.ACTIVE, Instant.now(clock)).stream().map(p -> views.forUser(p, language)).toList();
    }
}
