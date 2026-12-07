package com.kursbul.api.service.promotion.impl;

import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.promotion.AdminPromotionResponse;
import com.kursbul.api.dto.promotion.PromotionRequest;
import com.kursbul.api.entity.promotion.PromotionEntity;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.promotion.PromotionViews;
import com.kursbul.api.repository.promotion.PromotionRepository;
import com.kursbul.api.security.Caller;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.promotion.AdminPromotionService;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import com.kursbul.api.util.promotion.PromotionRules;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Doc 28. Only admins reach this (the controller checks the role from the database). The log entries hold ids, the status, the names
 * of the changed fields and the version: no sponsor text, no code.
 */
@Service
public class AdminPromotionServiceImpl implements AdminPromotionService {

    private final PromotionRepository promotions;
    private final PromotionViews views;
    private final AdminAudit audit;
    private final Clock clock;

    public AdminPromotionServiceImpl(PromotionRepository promotions, PromotionViews views, AdminAudit audit, Clock clock) {
        this.promotions = promotions;
        this.views = views;
        this.audit = audit;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminPromotionResponse> list(PromotionStatus status, int page, int size) {
        Sort order = Sort.by(Sort.Order.asc("sortOrder"), Sort.Order.desc("startsAt"), Sort.Order.asc("id"));
        PageRequest paging = PageRequest.of(page, size, order);
        var result = status == null ? promotions.findAll(paging) : promotions.findByStatus(status, paging);
        Instant now = Instant.now(clock);
        return PageResponse.of(result, p -> views.forAdmin(p, now));
    }

    @Override
    @Transactional(readOnly = true)
    public AdminPromotionResponse get(UUID id) {
        return views.forAdmin(find(id), Instant.now(clock));
    }

    @Override
    @Transactional
    public AdminPromotionResponse create(PromotionRequest req) {
        PromotionEntity p = new PromotionEntity();
        PromotionStatus status = req.status() == null ? PromotionStatus.DRAFT : req.status();
        requireSettableStatus(status);
        apply(p, req);
        p.setStatus(status);
        p.setCreatedBy(Caller.accountId());
        p = promotions.saveAndFlush(p);
        audit.record(ActivityActions.ADMIN_PROMOTION_CREATED, ActivityActions.TARGET_PROMOTION, p.getId(), null, null,
                AdminAudit.details(null, "status", status.name()));
        return views.forAdmin(p, Instant.now(clock));
    }

    @Override
    @Transactional
    public AdminPromotionResponse update(UUID id, PromotionRequest req) {
        if (req.version() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VERSION_REQUIRED", "Send the version you read.");
        }
        PromotionEntity p = find(id);
        if (p.getStatus() == PromotionStatus.ENDED) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMOTION_ENDED", "An ended promotion cannot be changed.");
        }
        if (!req.version().equals(p.getVersion())) {
            throw new ApiException(HttpStatus.CONFLICT, "STALE_VERSION", "Someone else changed this. Reload it and try again.");
        }
        if (req.status() != null) {
            requireSettableStatus(req.status());
        }
        List<String> changed = new ArrayList<>();
        PromotionStatus before = p.getStatus();
        collectChanges(p, req, changed);
        apply(p, req);
        if (req.status() != null) {
            p.setStatus(req.status());
        }
        if (p.getStatus() != before) {
            changed.add("status");
        }
        p = promotions.saveAndFlush(p);
        audit.record(ActivityActions.ADMIN_PROMOTION_CHANGED, ActivityActions.TARGET_PROMOTION, p.getId(), null, null,
                AdminAudit.details(null, "fields", changed, "status", p.getStatus().name(), "version", p.getVersion()));
        return views.forAdmin(p, Instant.now(clock));
    }

    @Override
    @Transactional
    public AdminPromotionResponse end(UUID id) {
        PromotionEntity p = find(id);
        if (p.getStatus() != PromotionStatus.ACTIVE) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMOTION_NOT_ACTIVE", "Only an active promotion can be ended.");
        }
        p.setStatus(PromotionStatus.ENDED);
        p = promotions.saveAndFlush(p);
        audit.record(ActivityActions.ADMIN_PROMOTION_ENDED, ActivityActions.TARGET_PROMOTION, p.getId(), null, null, AdminAudit.details(null));
        return views.forAdmin(p, Instant.now(clock));
    }

    @Override
    @Transactional
    public void delete(UUID id) {
        PromotionEntity p = find(id);
        if (p.getStatus() != PromotionStatus.DRAFT) {
            throw new ApiException(HttpStatus.CONFLICT, "PROMOTION_NOT_DRAFT", "Only a draft can be deleted. End an active promotion instead.");
        }
        promotions.delete(p);
        promotions.flush();
        audit.record(ActivityActions.ADMIN_PROMOTION_DELETED, ActivityActions.TARGET_PROMOTION, id, null, null, AdminAudit.details(null));
    }

    // ---------------------------------------------------------------- helpers

    private PromotionEntity find(UUID id) {
        return promotions.findById(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "PROMOTION_NOT_FOUND", "Promotion not found."));
    }

    private static void requireSettableStatus(PromotionStatus status) {
        if (status == PromotionStatus.ENDED) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PROMOTION_STATUS_INVALID", "A promotion is ended with the end route; the status here is DRAFT or ACTIVE.");
        }
    }

    /** Validates and copies the content fields (not the status, not the creator). */
    private static void apply(PromotionEntity p, PromotionRequest req) {
        PromotionRules.checkPeriod(req.startsAt(), req.endsAt());
        p.setSponsorName(req.sponsorName().trim());
        p.setTitleTr(req.titleTr().trim());
        p.setTitleEn(req.titleEn().trim());
        p.setBodyTr(Text.trimToNull(req.bodyTr()));
        p.setBodyEn(Text.trimToNull(req.bodyEn()));
        p.setCode(Text.trimToNull(req.code()));
        p.setUrl(PromotionRules.httpsUrl(req.url(), 300));
        p.setStartsAt(req.startsAt());
        p.setEndsAt(req.endsAt());
        p.setSortOrder(req.sortOrder() == null ? 0 : req.sortOrder());
    }

    /** Names of the content fields the request would change (compared before {@link #apply}). */
    private static void collectChanges(PromotionEntity p, PromotionRequest req, List<String> out) {
        add(out, "sponsorName", p.getSponsorName(), req.sponsorName().trim());
        add(out, "titleTr", p.getTitleTr(), req.titleTr().trim());
        add(out, "titleEn", p.getTitleEn(), req.titleEn().trim());
        add(out, "bodyTr", p.getBodyTr(), Text.trimToNull(req.bodyTr()));
        add(out, "bodyEn", p.getBodyEn(), Text.trimToNull(req.bodyEn()));
        add(out, "code", p.getCode(), Text.trimToNull(req.code()));
        add(out, "url", p.getUrl(), Text.trimToNull(req.url()));
        add(out, "startsAt", p.getStartsAt(), req.startsAt());
        add(out, "endsAt", p.getEndsAt(), req.endsAt());
        add(out, "sortOrder", p.getSortOrder(), req.sortOrder() == null ? 0 : req.sortOrder());
    }

    private static void add(List<String> out, String field, Object before, Object after) {
        if (!Objects.equals(before, after)) {
            out.add(field);
        }
    }
}
