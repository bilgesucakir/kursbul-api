package com.kursbul.api.util.course;

import com.kursbul.api.dto.course.CourseRequest;
import com.kursbul.api.dto.course.ScheduleSlotRequest;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.DiscountType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.course.CourseService;
import com.kursbul.api.util.Text;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/**
 * The rules of a course that need no database (doc 16): which fields belong to which course type, location mode versus
 * provider type, disability, period, schedule, price, equipment and fees. Branch, sub-branches and location (which
 * need lookups) are checked in {@link CourseService}. Every failure is a 400 with a fixed message.
 */
public final class CourseRules {

    static final int MAX_SLOTS = 21;
    static final String CURRENCY = "TRY";

    private CourseRules() {
    }

    /** The request after trimming and validation; nothing here is stored yet. */
    public record Normalized(CourseType type, LessonFormat lessonFormat, String name, String description, Integer branchId,
                      String customBranchName, Set<Integer> subBranchIds, boolean para, LocationMode locationMode, UUID locationId,
                      CourseGender gender, Short ageMin, Short ageMax, Short gradeMin, Short gradeMax, boolean allGradeLevels,
                      CourseLevel level, boolean tryoutRequired, boolean freeTrial,
                      CourseDisabilityApproach disabilityApproach, Set<DisabilityType> disabilityTypes, String disabilityOtherText,
                      String adaptationsText, Boolean companionAllowed, String healthWarnings, boolean healthReportRequired,
                      PeriodType periodType, LocalDate startDate, LocalDate endDate, List<ScheduleSlotRequest> slots,
                      boolean free, BigDecimal priceAmount, String currency, BillingPeriod billingPeriod, String priceNotes,
                      DiscountType discountType, BigDecimal discountValue, LocalDate discountEndsAt,
                      boolean equipmentNeeded, boolean equipmentProvided, boolean equipmentBuy, boolean equipmentRent,
                      String equipmentDescription, String equipmentCostNote, boolean hasOtherFees, List<String> otherFees,
                      Integer capacity, Short instructorCount, String instructorNames) {
    }

    public static Normalized normalize(CourseRequest r, ProviderType providerType) {
        String customBranch = Text.trimToNull(r.customBranchName());
        if ((r.branchId() == null) == (customBranch == null)) {
            throw bad("INVALID_BRANCH", "Give exactly one of branchId (a branch from the list) or customBranchName.");
        }
        if (r.subBranchIds() != null && !r.subBranchIds().isEmpty() && r.branchId() == null) {
            throw bad("SUB_BRANCH_MISMATCH", "Sub-branches need a branch from the list.");
        }

        // ---- type rules (research/course-types.md)
        CourseType type = r.type();
        boolean sports = type == CourseType.SPORTS;
        boolean education = type == CourseType.EDUCATION;
        boolean para = Boolean.TRUE.equals(r.para());
        boolean tryout = Boolean.TRUE.equals(r.tryoutRequired());
        boolean healthReport = Boolean.TRUE.equals(r.healthReportRequired());
        if (!sports) {
            if (tryout) {
                throw bad("TRYOUT_SPORTS_ONLY", "Tryouts are only for sports courses.");
            }
            if (para) {
                throw bad("PARA_SPORTS_ONLY", "The para / adapted flag is only for sports courses.");
            }
            if (r.gender() != CourseGender.ALL) {
                throw bad("GENDER_SPORTS_ONLY", "Only sports courses can be for one gender; the others are for everyone (ALL).");
            }
            if (healthReport) {
                throw bad("HEALTH_REPORT_SPORTS_ONLY", "\"Health report required\" is only for sports courses.");
            }
        }

        Short ageMin = null;
        Short ageMax = null;
        Short gradeMin = null;
        Short gradeMax = null;
        boolean allGrades = Boolean.TRUE.equals(r.allGradeLevels());
        if (education) {
            if (r.ageMin() != null || r.ageMax() != null) {
                throw bad("AGE_NOT_FOR_EDUCATION", "Education courses use a grade range instead of an age range.");
            }
            if (allGrades) {
                if (r.gradeMin() != null || r.gradeMax() != null) {
                    throw bad("GRADES_INCONSISTENT", "With allGradeLevels, leave gradeMin and gradeMax empty.");
                }
            } else {
                if (r.gradeMin() == null || r.gradeMax() == null) {
                    throw bad("GRADES_REQUIRED", "Give gradeMin and gradeMax (1 to 12 = school grades, 13 = university) or set allGradeLevels.");
                }
                if (r.gradeMin() > r.gradeMax()) {
                    throw bad("INVALID_GRADE_RANGE", "The minimum grade cannot be higher than the maximum grade.");
                }
                gradeMin = r.gradeMin().shortValue();
                gradeMax = r.gradeMax().shortValue();
            }
        } else {
            if (r.gradeMin() != null || r.gradeMax() != null || allGrades) {
                throw bad("GRADES_EDUCATION_ONLY", "Grades are only for education courses.");
            }
            if (r.ageMin() == null) {
                throw bad("AGE_REQUIRED", "Give the minimum age.");
            }
            if (r.ageMax() != null && r.ageMin() > r.ageMax()) {
                throw bad("INVALID_AGE_RANGE", "The minimum age cannot be higher than the maximum age.");
            }
            ageMin = r.ageMin().shortValue();
            ageMax = r.ageMax() == null ? null : r.ageMax().shortValue();
        }

        // ---- where it happens
        checkLocationMode(providerType, r.locationMode());
        if (r.locationMode() == LocationMode.VENUE) {
            if (r.locationId() == null) {
                throw bad("LOCATION_REQUIRED", "Choose one of the provider's locations.");
            }
        } else if (r.locationId() != null) {
            throw bad("LOCATION_MODE_MISMATCH", "A location can only be given when locationMode is VENUE.");
        }

        // ---- disability
        Set<DisabilityType> types = EnumSet.noneOf(DisabilityType.class);
        if (r.disabilityTypes() != null) {
            types.addAll(r.disabilityTypes());
        }
        String otherText = Text.trimToNull(r.disabilityOtherText());
        if (r.disabilityApproach() == CourseDisabilityApproach.STANDARD) {
            if (!types.isEmpty() || otherText != null) {
                throw bad("DISABILITY_INFO_INCONSISTENT", "Disability types and the other-type text need an inclusive or disability-specific approach.");
            }
        } else {
            if (types.isEmpty()) {
                throw bad("DISABILITY_TYPES_REQUIRED", "Choose at least one disability type.");
            }
            if (types.contains(DisabilityType.OTHER) && otherText == null) {
                throw bad("DISABILITY_OTHER_TEXT_REQUIRED", "Describe the other disability type.");
            }
            if (!types.contains(DisabilityType.OTHER) && otherText != null) {
                throw bad("DISABILITY_INFO_INCONSISTENT", "The other-type text is only for the OTHER disability type.");
            }
        }

        // ---- period
        LocalDate start = r.startDate();
        LocalDate end = r.endDate();
        if (r.periodType() == PeriodType.ALL_YEAR) {
            if (start != null || end != null) {
                throw bad("PERIOD_DATES_NOT_ALLOWED", "An all-year course has no start and end date.");
            }
        } else {
            if (start == null || end == null) {
                throw bad("PERIOD_DATES_REQUIRED", "Seasonal and fixed-duration courses need a start and an end date.");
            }
            if (end.isBefore(start)) {
                throw bad("INVALID_DATE_RANGE", "The end date cannot be before the start date.");
            }
        }

        // ---- weekly schedule
        List<ScheduleSlotRequest> slots = checkSchedule(r.scheduleSlots());

        // ---- price
        boolean free = Boolean.TRUE.equals(r.free());
        BigDecimal amount = r.priceAmount();
        if (!CURRENCY.equals(r.currency() == null ? CURRENCY : r.currency().trim().toUpperCase(java.util.Locale.ROOT))) {
            throw bad("UNSUPPORTED_CURRENCY", "Only TRY is supported for now.");
        }
        if (free) {
            if (amount != null || r.billingPeriod() != null) {
                throw bad("PRICE_INCONSISTENT", "A free course has no price amount and no billing period.");
            }
        } else {
            if (amount == null || amount.signum() <= 0) {
                throw bad("PRICE_REQUIRED", "Give a price above 0, or mark the course as free.");
            }
            if (r.billingPeriod() == null) {
                throw bad("BILLING_PERIOD_REQUIRED", "Choose what the price is for (one time, per month, per term, per year or per session).");
            }
        }

        // ---- discount (İndirim, doc 16): display only, so it needs a price to be taken off
        DiscountType discountType = r.discountType();
        BigDecimal discountValue = r.discountValue();
        LocalDate discountEndsAt = r.discountEndsAt();
        boolean anyDiscount = discountType != null || discountValue != null || discountEndsAt != null;
        if (anyDiscount && free) {
            throw bad("DISCOUNT_ON_FREE_COURSE", "A free course cannot have a discount.");
        }
        if (anyDiscount) {
            if (discountType == null || discountValue == null) {
                throw bad("DISCOUNT_INCONSISTENT", "Give the discount type and the discount value together, or leave all discount fields empty.");
            }
            checkDiscountValue(discountType, discountValue, amount);
            discountValue = discountValue.setScale(2, RoundingMode.HALF_UP);
        }

        // ---- equipment
        boolean needed = Boolean.TRUE.equals(r.equipmentNeeded());
        boolean provided = Boolean.TRUE.equals(r.equipmentProvided());
        boolean buy = Boolean.TRUE.equals(r.equipmentBuy());
        boolean rent = Boolean.TRUE.equals(r.equipmentRent());
        String equipmentDescription = Text.trimToNull(r.equipmentDescription());
        String equipmentCost = Text.trimToNull(r.equipmentCostNote());
        if (!needed) {
            if (provided || buy || rent || equipmentDescription != null || equipmentCost != null) {
                throw bad("EQUIPMENT_INCONSISTENT", "No equipment is needed, so leave the equipment details empty.");
            }
        } else {
            if (!provided && !buy && !rent) {
                throw bad("EQUIPMENT_METHOD_REQUIRED", "Say how the equipment is provided: by the course, bought or rented.");
            }
            if ((buy || rent) && equipmentDescription == null) {
                throw bad("EQUIPMENT_DESCRIPTION_REQUIRED", "Say what equipment is needed.");
            }
        }

        // ---- other fees (names only)
        List<String> fees = new ArrayList<>();
        if (r.otherFees() != null) {
            for (String f : r.otherFees()) {
                String t = Text.trimToNull(f);
                if (t != null) {
                    fees.add(t);
                }
            }
        }
        boolean hasFees = Boolean.TRUE.equals(r.hasOtherFees());
        if (hasFees && fees.isEmpty()) {
            throw bad("OTHER_FEES_REQUIRED", "List the other fees (names only), or answer No.");
        }
        if (!hasFees && !fees.isEmpty()) {
            throw bad("OTHER_FEES_INCONSISTENT", "There are no other fees, so leave the list empty.");
        }

        return new Normalized(type, r.lessonFormat(), r.name().trim(), Text.trimToNull(r.description()), r.branchId(), customBranch,
                r.subBranchIds() == null ? Set.of() : new LinkedHashSet<>(r.subBranchIds()), para, r.locationMode(), r.locationId(),
                r.gender(), ageMin, ageMax, gradeMin, gradeMax, education && allGrades, r.level(), tryout,
                Boolean.TRUE.equals(r.freeTrial()), r.disabilityApproach(), types, otherText,
                Text.trimToNull(r.adaptationsText()), r.companionAllowed(), Text.trimToNull(r.healthWarnings()), healthReport,
                r.periodType(), start, end, slots, free, free ? null : amount, CURRENCY, free ? null : r.billingPeriod(),
                Text.trimToNull(r.priceNotes()), discountType, discountValue, discountEndsAt, needed, needed && provided, needed && buy, needed && rent, equipmentDescription,
                equipmentCost, hasFees, fees, r.capacity(), r.instructorCount() == null ? null : r.instructorCount().shortValue(),
                Text.trimToNull(r.instructorNames()));
    }

    /** ONLINE is allowed for everyone; the "no address" modes only for an individual instructor (doc 02). */
    public static void checkLocationMode(ProviderType providerType, LocationMode mode) {
        boolean noAddress = mode == LocationMode.CLIENT_HOME || mode == LocationMode.OUTDOORS || mode == LocationMode.TO_BE_AGREED;
        if (noAddress && providerType != ProviderType.INDIVIDUAL) {
            throw bad("LOCATION_MODE_NOT_ALLOWED",
                    "Only individual instructors can teach at the client's home, outdoors or at a place to be agreed. Choose a venue or ONLINE.");
        }
    }

    /** 1 to 21 slots, end after start, no two slots overlapping on the same day. Returns them sorted by day and start. */
    private static List<ScheduleSlotRequest> checkSchedule(List<ScheduleSlotRequest> in) {
        if (in == null || in.isEmpty() || in.size() > MAX_SLOTS) {
            throw bad("INVALID_SCHEDULE", "Give 1 to " + MAX_SLOTS + " weekly slots.");
        }
        List<ScheduleSlotRequest> slots = new ArrayList<>(in);
        for (ScheduleSlotRequest s : slots) {
            if (!s.endTime().isAfter(s.startTime())) {
                throw bad("INVALID_SCHEDULE", "In every slot the end time must be after the start time.");
            }
        }
        slots.sort(Comparator.comparing(ScheduleSlotRequest::dayOfWeek).thenComparing(ScheduleSlotRequest::startTime));
        for (int i = 1; i < slots.size(); i++) {
            ScheduleSlotRequest a = slots.get(i - 1);
            ScheduleSlotRequest b = slots.get(i);
            LocalTime aEnd = a.endTime();
            if (a.dayOfWeek().equals(b.dayOfWeek()) && b.startTime().isBefore(aEnd)) {
                throw bad("SCHEDULE_OVERLAP", "Two slots on the same day overlap.");
            }
        }
        return slots;
    }

    /** Percent: 1 to 99. Amount: above 0 and below the price. Anything else is 400 INVALID_DISCOUNT. */
    private static void checkDiscountValue(DiscountType type, BigDecimal value, BigDecimal price) {
        if (value.scale() > 2) {
            throw bad("INVALID_DISCOUNT", "The discount value can have at most 2 decimals.");
        }
        if (type == DiscountType.PERCENT) {
            if (value.compareTo(BigDecimal.ONE) < 0 || value.compareTo(new BigDecimal("99")) > 0) {
                throw bad("INVALID_DISCOUNT", "A percent discount must be between 1 and 99.");
            }
        } else if (value.signum() <= 0 || value.compareTo(price) >= 0) {
            throw bad("INVALID_DISCOUNT", "An amount discount must be above 0 and below the price.");
        }
    }

    /** The price after the discount, 2 decimals (percent rounded half up). Same billing period as the price. */
    public static BigDecimal discountedPrice(DiscountType type, BigDecimal value, BigDecimal price) {
        if (type == null || value == null || price == null) {
            return null;
        }
        BigDecimal result = type == DiscountType.PERCENT
                ? price.multiply(BigDecimal.valueOf(100).subtract(value)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                : price.subtract(value);
        return result.setScale(2, RoundingMode.HALF_UP);
    }

    /** A discount is active while it is set and its last day (an Istanbul calendar day) has not passed. */
    public static boolean isDiscountActive(DiscountType type, LocalDate endsAt, LocalDate today) {
        return type != null && (endsAt == null || !endsAt.isBefore(today));
    }

    public static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }
}
