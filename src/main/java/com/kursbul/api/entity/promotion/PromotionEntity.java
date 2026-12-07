package com.kursbul.api.entity.promotion;

import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.promotion.enums.PromotionStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * A sponsor promotion, "Kampanya" (doc 28, doc 12). Made only by the admin; not tied to a provider or a course. {@code createdBy}
 * and {@code logoImageId} are plain ids (the database sets them to null when the account or the image goes).
 */
@Entity
@Table(name = "promotion")
public class PromotionEntity extends AuditedEntity {

    @Column(name = "sponsor_name", nullable = false, length = 100)
    private String sponsorName;

    @Column(name = "title_tr", nullable = false, length = 100)
    private String titleTr;

    @Column(name = "title_en", nullable = false, length = 100)
    private String titleEn;

    @Column(name = "body_tr", length = 1000)
    private String bodyTr;

    @Column(name = "body_en", length = 1000)
    private String bodyEn;

    @Column(name = "code", length = 40)
    private String code;

    @Column(name = "url", length = 300)
    private String url;

    @Column(name = "logo_image_id")
    private UUID logoImageId;

    @Column(name = "starts_at", nullable = false)
    private Instant startsAt;

    @Column(name = "ends_at", nullable = false)
    private Instant endsAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private PromotionStatus status = PromotionStatus.DRAFT;

    @Column(name = "sort_order", nullable = false)
    private Integer sortOrder = 0;

    @Column(name = "created_by")
    private UUID createdBy;

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    public String getSponsorName() {
        return sponsorName;
    }

    public void setSponsorName(String sponsorName) {
        this.sponsorName = sponsorName;
    }

    public String getTitleTr() {
        return titleTr;
    }

    public void setTitleTr(String titleTr) {
        this.titleTr = titleTr;
    }

    public String getTitleEn() {
        return titleEn;
    }

    public void setTitleEn(String titleEn) {
        this.titleEn = titleEn;
    }

    public String getBodyTr() {
        return bodyTr;
    }

    public void setBodyTr(String bodyTr) {
        this.bodyTr = bodyTr;
    }

    public String getBodyEn() {
        return bodyEn;
    }

    public void setBodyEn(String bodyEn) {
        this.bodyEn = bodyEn;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getUrl() {
        return url;
    }

    public void setUrl(String url) {
        this.url = url;
    }

    public UUID getLogoImageId() {
        return logoImageId;
    }

    public void setLogoImageId(UUID logoImageId) {
        this.logoImageId = logoImageId;
    }

    public Instant getStartsAt() {
        return startsAt;
    }

    public void setStartsAt(Instant startsAt) {
        this.startsAt = startsAt;
    }

    public Instant getEndsAt() {
        return endsAt;
    }

    public void setEndsAt(Instant endsAt) {
        this.endsAt = endsAt;
    }

    public PromotionStatus getStatus() {
        return status;
    }

    public void setStatus(PromotionStatus status) {
        this.status = status;
    }

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(UUID createdBy) {
        this.createdBy = createdBy;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }
}
