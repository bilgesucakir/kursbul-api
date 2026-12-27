package com.kursbul.api.entity.course;

import com.kursbul.api.entity.common.AuditedEntity;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.DiscountType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.location.LocationEntity;
import com.kursbul.api.entity.provider.ProviderEntity;
import com.kursbul.api.entity.reference.BranchEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

/**
 * One concrete offering of a provider (doc 12, section 6).
 * <p>CHECK constraints for the migration:
 * <ul>
 * <li>exactly one of {@code branch_id} / {@code custom_branch_name} is set
 * <li>{@code location_id} is required when {@code location_mode = VENUE}
 * <li>{@code age_max >= age_min} (age_max null = open)
 * <li>{@code start_date} and {@code end_date} required for SEASONAL / FIXED_DURATION
 * <li>{@code price_amount} required when not free
 * <li>if {@code equipment_needed}, at least one of provided / buy / rent is true; {@code equipment_description} required if buy or rent
 * </ul>
 * <p>Indexes for the migration: B-tree on {@code (status, branch_id, gender, age_min, age_max)}; trigram GIN on {@code name} and {@code custom_branch_name}.
 * <p>Service rule: at least one {@code course_disability_type} when the approach is not STANDARD.
 */
@Entity
@Table(name = "course")
public class CourseEntity extends AuditedEntity {

    @Version
    @Column(name = "version", nullable = false)
    private Integer version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "provider_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ProviderEntity provider;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CourseStatus status;

    /** Must equal the type of the branch's category; the service keeps it in step (custom-branch courses have no branch). */
    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 30)
    private CourseType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "lesson_format", nullable = false, length = 30)
    private LessonFormat lessonFormat;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "description", length = 5000)
    private String description;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "branch_id")
    private BranchEntity branch;

    @Column(name = "custom_branch_name", length = 80)
    private String customBranchName;

    @Column(name = "is_para", nullable = false)
    private Boolean para;

    @Enumerated(EnumType.STRING)
    @Column(name = "location_mode", nullable = false, length = 30)
    private LocationMode locationMode;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "location_id")
    private LocationEntity location;

    @Enumerated(EnumType.STRING)
    @Column(name = "gender", nullable = false, length = 30)
    private CourseGender gender;

    /** Null for EDUCATION courses (they use grades instead, V10). */
    @Column(name = "age_min")
    private Short ageMin;

    @Column(name = "age_max")
    private Short ageMax;

    /** EDUCATION only: 1 to 12 = school grades, 13 = university. Both null when {@code allGradeLevels} (V10). */
    @Column(name = "grade_min")
    private Short gradeMin;

    @Column(name = "grade_max")
    private Short gradeMax;

    /** EDUCATION only: "all levels" (then both grades are null). */
    @Column(name = "all_grade_levels", nullable = false)
    private Boolean allGradeLevels = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "level", length = 30)
    private CourseLevel level;

    @Column(name = "tryout_required", nullable = false)
    private Boolean tryoutRequired;

    @Column(name = "free_trial", nullable = false)
    private Boolean freeTrial = false;

    @Enumerated(EnumType.STRING)
    @Column(name = "disability_approach", nullable = false, length = 30)
    private CourseDisabilityApproach disabilityApproach;

    @Column(name = "disability_other_text", length = 200)
    private String disabilityOtherText;

    @Column(name = "adaptations_text", length = 1000)
    private String adaptationsText;

    @Column(name = "companion_allowed")
    private Boolean companionAllowed;

    @Column(name = "health_warnings", length = 1000)
    private String healthWarnings;

    @Column(name = "health_report_required", nullable = false)
    private Boolean healthReportRequired;

    @Enumerated(EnumType.STRING)
    @Column(name = "period_type", nullable = false, length = 30)
    private PeriodType periodType;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @Column(name = "is_free", nullable = false)
    private Boolean free;

    @Column(name = "price_amount", precision = 10, scale = 2)
    private BigDecimal priceAmount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", length = 3, columnDefinition = "char(3)")
    private String currency = "TRY";

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_period", length = 30)
    private BillingPeriod billingPeriod;

    /** The payment period of a MONTHLY course as days of the month (V36, doc 33 section 17); both null = reminders off. Set only through the dues reminder routes. */
    @Column(name = "dues_reminder_start_day")
    private Short duesReminderStartDay;

    @Column(name = "dues_reminder_end_day")
    private Short duesReminderEndDay;

    /** The days in which the fee of a ONE_TIME course is expected (V40, doc 33 section 18); both null = not set. Set only through the payment window routes. */
    @Column(name = "dues_window_start")
    private LocalDate duesWindowStart;

    @Column(name = "dues_window_end")
    private LocalDate duesWindowEnd;

    @Column(name = "price_notes", length = 300)
    private String priceNotes;

    /** The kurum's own discount (İndirim, V26, doc 16): display only. Type and value are both set or both null. */
    @Enumerated(EnumType.STRING)
    @Column(name = "discount_type", length = 20)
    private DiscountType discountType;

    @Column(name = "discount_value", precision = 10, scale = 2)
    private BigDecimal discountValue;

    /** The last day the discount shows (Europe/Istanbul calendar day), null = no end. */
    @Column(name = "discount_ends_at")
    private LocalDate discountEndsAt;

    @Column(name = "equipment_needed", nullable = false)
    private Boolean equipmentNeeded;

    @Column(name = "equipment_provided")
    private Boolean equipmentProvided;

    @Column(name = "equipment_buy")
    private Boolean equipmentBuy;

    @Column(name = "equipment_rent")
    private Boolean equipmentRent;

    @Column(name = "equipment_description", length = 500)
    private String equipmentDescription;

    @Column(name = "equipment_cost_note", length = 200)
    private String equipmentCostNote;

    @Column(name = "has_other_fees", nullable = false)
    private Boolean hasOtherFees;

    @Column(name = "capacity")
    private Integer capacity;

    @Column(name = "accepting_applications", nullable = false)
    private Boolean acceptingApplications = true;

    @Column(name = "instructor_count")
    private Short instructorCount;

    @Column(name = "instructor_names", length = 300)
    private String instructorNames;

    @Column(name = "published_at")
    private Instant publishedAt;

    /** Admin hold (V17): set by an admin takedown, blocks publishing until an admin releases it. Null = no hold. */
    @Column(name = "admin_hold_at")
    private Instant adminHoldAt;

    /** Why the admin took the course down. Shown to the provider's team, never to the public. */
    @Column(name = "admin_hold_note", length = 500)
    private String adminHoldNote;

    public Instant getAdminHoldAt() {
        return adminHoldAt;
    }

    public void setAdminHoldAt(Instant adminHoldAt) {
        this.adminHoldAt = adminHoldAt;
    }

    public String getAdminHoldNote() {
        return adminHoldNote;
    }

    public void setAdminHoldNote(String adminHoldNote) {
        this.adminHoldNote = adminHoldNote;
    }

    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CourseScheduleSlotEntity> scheduleSlots = new ArrayList<>();

    @OneToMany(mappedBy = "course", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CourseOtherFeeEntity> otherFees = new ArrayList<>();

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public ProviderEntity getProvider() {
        return provider;
    }

    public void setProvider(ProviderEntity provider) {
        this.provider = provider;
    }

    public CourseStatus getStatus() {
        return status;
    }

    public void setStatus(CourseStatus status) {
        this.status = status;
    }

    public CourseType getType() {
        return type;
    }

    public void setType(CourseType type) {
        this.type = type;
    }

    public LessonFormat getLessonFormat() {
        return lessonFormat;
    }

    public void setLessonFormat(LessonFormat lessonFormat) {
        this.lessonFormat = lessonFormat;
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

    public BranchEntity getBranch() {
        return branch;
    }

    public void setBranch(BranchEntity branch) {
        this.branch = branch;
    }

    public String getCustomBranchName() {
        return customBranchName;
    }

    public void setCustomBranchName(String customBranchName) {
        this.customBranchName = customBranchName;
    }

    public Boolean getPara() {
        return para;
    }

    public void setPara(Boolean para) {
        this.para = para;
    }

    public LocationMode getLocationMode() {
        return locationMode;
    }

    public void setLocationMode(LocationMode locationMode) {
        this.locationMode = locationMode;
    }

    public LocationEntity getLocation() {
        return location;
    }

    public void setLocation(LocationEntity location) {
        this.location = location;
    }

    public CourseGender getGender() {
        return gender;
    }

    public void setGender(CourseGender gender) {
        this.gender = gender;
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

    public Short getGradeMin() {
        return gradeMin;
    }

    public void setGradeMin(Short gradeMin) {
        this.gradeMin = gradeMin;
    }

    public Short getGradeMax() {
        return gradeMax;
    }

    public void setGradeMax(Short gradeMax) {
        this.gradeMax = gradeMax;
    }

    public Boolean getAllGradeLevels() {
        return allGradeLevels;
    }

    public void setAllGradeLevels(Boolean allGradeLevels) {
        this.allGradeLevels = allGradeLevels;
    }

    public CourseLevel getLevel() {
        return level;
    }

    public void setLevel(CourseLevel level) {
        this.level = level;
    }

    public Boolean getTryoutRequired() {
        return tryoutRequired;
    }

    public void setTryoutRequired(Boolean tryoutRequired) {
        this.tryoutRequired = tryoutRequired;
    }

    public Boolean getFreeTrial() {
        return freeTrial;
    }

    public void setFreeTrial(Boolean freeTrial) {
        this.freeTrial = freeTrial;
    }

    public CourseDisabilityApproach getDisabilityApproach() {
        return disabilityApproach;
    }

    public void setDisabilityApproach(CourseDisabilityApproach disabilityApproach) {
        this.disabilityApproach = disabilityApproach;
    }

    public String getDisabilityOtherText() {
        return disabilityOtherText;
    }

    public void setDisabilityOtherText(String disabilityOtherText) {
        this.disabilityOtherText = disabilityOtherText;
    }

    public String getAdaptationsText() {
        return adaptationsText;
    }

    public void setAdaptationsText(String adaptationsText) {
        this.adaptationsText = adaptationsText;
    }

    public Boolean getCompanionAllowed() {
        return companionAllowed;
    }

    public void setCompanionAllowed(Boolean companionAllowed) {
        this.companionAllowed = companionAllowed;
    }

    public String getHealthWarnings() {
        return healthWarnings;
    }

    public void setHealthWarnings(String healthWarnings) {
        this.healthWarnings = healthWarnings;
    }

    public Boolean getHealthReportRequired() {
        return healthReportRequired;
    }

    public void setHealthReportRequired(Boolean healthReportRequired) {
        this.healthReportRequired = healthReportRequired;
    }

    public PeriodType getPeriodType() {
        return periodType;
    }

    public void setPeriodType(PeriodType periodType) {
        this.periodType = periodType;
    }

    public LocalDate getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDate startDate) {
        this.startDate = startDate;
    }

    public LocalDate getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDate endDate) {
        this.endDate = endDate;
    }

    public Boolean getFree() {
        return free;
    }

    public void setFree(Boolean free) {
        this.free = free;
    }

    public BigDecimal getPriceAmount() {
        return priceAmount;
    }

    public void setPriceAmount(BigDecimal priceAmount) {
        this.priceAmount = priceAmount;
    }

    public String getCurrency() {
        return currency;
    }

    public void setCurrency(String currency) {
        this.currency = currency;
    }

    public BillingPeriod getBillingPeriod() {
        return billingPeriod;
    }

    public void setBillingPeriod(BillingPeriod billingPeriod) {
        this.billingPeriod = billingPeriod;
    }

    public Short getDuesReminderStartDay() {
        return duesReminderStartDay;
    }

    public void setDuesReminderStartDay(Short duesReminderStartDay) {
        this.duesReminderStartDay = duesReminderStartDay;
    }

    public Short getDuesReminderEndDay() {
        return duesReminderEndDay;
    }

    public void setDuesReminderEndDay(Short duesReminderEndDay) {
        this.duesReminderEndDay = duesReminderEndDay;
    }

    public LocalDate getDuesWindowStart() {
        return duesWindowStart;
    }

    public void setDuesWindowStart(LocalDate duesWindowStart) {
        this.duesWindowStart = duesWindowStart;
    }

    public LocalDate getDuesWindowEnd() {
        return duesWindowEnd;
    }

    public void setDuesWindowEnd(LocalDate duesWindowEnd) {
        this.duesWindowEnd = duesWindowEnd;
    }

    public DiscountType getDiscountType() {
        return discountType;
    }

    public void setDiscountType(DiscountType discountType) {
        this.discountType = discountType;
    }

    public BigDecimal getDiscountValue() {
        return discountValue;
    }

    public void setDiscountValue(BigDecimal discountValue) {
        this.discountValue = discountValue;
    }

    public LocalDate getDiscountEndsAt() {
        return discountEndsAt;
    }

    public void setDiscountEndsAt(LocalDate discountEndsAt) {
        this.discountEndsAt = discountEndsAt;
    }

    public String getPriceNotes() {
        return priceNotes;
    }

    public void setPriceNotes(String priceNotes) {
        this.priceNotes = priceNotes;
    }

    public Boolean getEquipmentNeeded() {
        return equipmentNeeded;
    }

    public void setEquipmentNeeded(Boolean equipmentNeeded) {
        this.equipmentNeeded = equipmentNeeded;
    }

    public Boolean getEquipmentProvided() {
        return equipmentProvided;
    }

    public void setEquipmentProvided(Boolean equipmentProvided) {
        this.equipmentProvided = equipmentProvided;
    }

    public Boolean getEquipmentBuy() {
        return equipmentBuy;
    }

    public void setEquipmentBuy(Boolean equipmentBuy) {
        this.equipmentBuy = equipmentBuy;
    }

    public Boolean getEquipmentRent() {
        return equipmentRent;
    }

    public void setEquipmentRent(Boolean equipmentRent) {
        this.equipmentRent = equipmentRent;
    }

    public String getEquipmentDescription() {
        return equipmentDescription;
    }

    public void setEquipmentDescription(String equipmentDescription) {
        this.equipmentDescription = equipmentDescription;
    }

    public String getEquipmentCostNote() {
        return equipmentCostNote;
    }

    public void setEquipmentCostNote(String equipmentCostNote) {
        this.equipmentCostNote = equipmentCostNote;
    }

    public Boolean getHasOtherFees() {
        return hasOtherFees;
    }

    public void setHasOtherFees(Boolean hasOtherFees) {
        this.hasOtherFees = hasOtherFees;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Boolean getAcceptingApplications() {
        return acceptingApplications;
    }

    public void setAcceptingApplications(Boolean acceptingApplications) {
        this.acceptingApplications = acceptingApplications;
    }

    public Short getInstructorCount() {
        return instructorCount;
    }

    public void setInstructorCount(Short instructorCount) {
        this.instructorCount = instructorCount;
    }

    public String getInstructorNames() {
        return instructorNames;
    }

    public void setInstructorNames(String instructorNames) {
        this.instructorNames = instructorNames;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public List<CourseScheduleSlotEntity> getScheduleSlots() {
        return scheduleSlots;
    }

    public void setScheduleSlots(List<CourseScheduleSlotEntity> scheduleSlots) {
        this.scheduleSlots = scheduleSlots;
    }

    public List<CourseOtherFeeEntity> getOtherFees() {
        return otherFees;
    }

    public void setOtherFees(List<CourseOtherFeeEntity> otherFees) {
        this.otherFees = otherFees;
    }
}
