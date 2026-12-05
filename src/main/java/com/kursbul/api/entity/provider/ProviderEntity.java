package com.kursbul.api.entity.provider;

import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.plan.PlanEntity;
import com.kursbul.api.entity.provider.enums.ProviderDisabilityApproach;
import com.kursbul.api.entity.provider.enums.ProviderType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

/**
 * Whoever offers courses: club, school, municipality or individual (doc 12, section 3).
 * <p>CHECK for the migration: {@code phone IS NOT NULL OR email IS NOT NULL}.
 * <p>Branches offered are derived from the provider's courses, not stored.
 */
@Entity
@Table(name = "provider")
public class ProviderEntity extends AuditedEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @Enumerated(EnumType.STRING)
    @Column(name = "provider_type", nullable = false, length = 30)
    private ProviderType providerType;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 5000)
    private String description;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "email", length = 254)
    private String email;

    @Column(name = "website", length = 300)
    private String website;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "social_links", columnDefinition = "jsonb")
    private Map<String, Object> socialLinks;

    @Column(name = "working_hours_text", length = 300)
    private String workingHoursText;

    @Column(name = "age_min")
    private Short ageMin;

    @Column(name = "age_max")
    private Short ageMax;

    @Column(name = "activities_text", length = 2000)
    private String activitiesText;

    @Column(name = "active_athlete_count")
    private Integer activeAthleteCount;

    @Column(name = "works_with_disabilities")
    private Boolean worksWithDisabilities;

    @Enumerated(EnumType.STRING)
    @Column(name = "disability_approach", length = 30)
    private ProviderDisabilityApproach disabilityApproach;

    @Column(name = "staff_experience_text", length = 2000)
    private String staffExperienceText;

    @Column(name = "disability_notes", length = 2000)
    private String disabilityNotes;

    @Column(name = "disability_other_text", length = 200)
    private String disabilityOtherText;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "logo_image_id")
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private ImageEntity logoImage;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "plan_id", nullable = false)
    private PlanEntity plan;

    /** Admin switch (V12): an inactive provider and its courses are hidden from the public. Read only for providers. */
    @Column(name = "active", nullable = false)
    private Boolean active = true;

    /** V18: the provider wants the monthly summary PDF by email (sent to its OWNER accounts). Default on. */
    @Column(name = "monthly_summary_email", nullable = false)
    private boolean monthlySummaryEmail = true;

    public boolean isMonthlySummaryEmail() {
        return monthlySummaryEmail;
    }

    public void setMonthlySummaryEmail(boolean monthlySummaryEmail) {
        this.monthlySummaryEmail = monthlySummaryEmail;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public ProviderType getProviderType() {
        return providerType;
    }

    public void setProviderType(ProviderType providerType) {
        this.providerType = providerType;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getWebsite() {
        return website;
    }

    public void setWebsite(String website) {
        this.website = website;
    }

    public Map<String, Object> getSocialLinks() {
        return socialLinks;
    }

    public void setSocialLinks(Map<String, Object> socialLinks) {
        this.socialLinks = socialLinks;
    }

    public String getWorkingHoursText() {
        return workingHoursText;
    }

    public void setWorkingHoursText(String workingHoursText) {
        this.workingHoursText = workingHoursText;
    }

    public Short getAgeMin() {
        return ageMin;
    }

    public void setAgeMin(Short ageMin) {
        this.ageMin = ageMin;
    }

    public Short getAgeMax() {
        return ageMax;
    }

    public void setAgeMax(Short ageMax) {
        this.ageMax = ageMax;
    }

    public String getActivitiesText() {
        return activitiesText;
    }

    public void setActivitiesText(String activitiesText) {
        this.activitiesText = activitiesText;
    }

    public Integer getActiveAthleteCount() {
        return activeAthleteCount;
    }

    public void setActiveAthleteCount(Integer activeAthleteCount) {
        this.activeAthleteCount = activeAthleteCount;
    }

    public Boolean getWorksWithDisabilities() {
        return worksWithDisabilities;
    }

    public void setWorksWithDisabilities(Boolean worksWithDisabilities) {
        this.worksWithDisabilities = worksWithDisabilities;
    }

    public ProviderDisabilityApproach getDisabilityApproach() {
        return disabilityApproach;
    }

    public void setDisabilityApproach(ProviderDisabilityApproach disabilityApproach) {
        this.disabilityApproach = disabilityApproach;
    }

    public String getStaffExperienceText() {
        return staffExperienceText;
    }

    public void setStaffExperienceText(String staffExperienceText) {
        this.staffExperienceText = staffExperienceText;
    }

    public String getDisabilityNotes() {
        return disabilityNotes;
    }

    public void setDisabilityNotes(String disabilityNotes) {
        this.disabilityNotes = disabilityNotes;
    }

    public String getDisabilityOtherText() {
        return disabilityOtherText;
    }

    public void setDisabilityOtherText(String disabilityOtherText) {
        this.disabilityOtherText = disabilityOtherText;
    }

    public ImageEntity getLogoImage() {
        return logoImage;
    }

    public void setLogoImage(ImageEntity logoImage) {
        this.logoImage = logoImage;
    }

    public PlanEntity getPlan() {
        return plan;
    }

    public void setPlan(PlanEntity plan) {
        this.plan = plan;
    }
}
