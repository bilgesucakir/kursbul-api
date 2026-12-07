package com.kursbul.api.dto.course;

import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.DiscountType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.reference.enums.CourseType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Create and full update of a course (doc 16). Only the fields below are accepted: the provider, status, publish time,
 * "accepting applications" (own endpoint) and ids come from the server. {@code version} is required on update and
 * ignored on create. The type rules (which fields are for which course type), branch, location, schedule, price and
 * equipment rules are checked in the service.
 */
public record CourseRequest(
        Integer version,
        @NotNull CourseType type,
        @NotNull LessonFormat lessonFormat,
        @NotBlank @Size(max = 150) String name,
        @Size(max = 5000) String description,
        // Exactly one of branchId / customBranchName.
        Integer branchId,
        @Size(max = 80) String customBranchName,
        @Size(max = 10) Set<Integer> subBranchIds,
        Boolean para,
        @NotNull LocationMode locationMode,
        UUID locationId,
        // Audience.
        @NotNull CourseGender gender,
        @Min(0) @Max(120) Integer ageMin,
        @Min(0) @Max(120) Integer ageMax,
        @Min(1) @Max(13) Integer gradeMin,
        @Min(1) @Max(13) Integer gradeMax,
        Boolean allGradeLevels,
        CourseLevel level,
        Boolean tryoutRequired,
        Boolean freeTrial,
        // Disability and health.
        @NotNull CourseDisabilityApproach disabilityApproach,
        @Size(max = 10) Set<DisabilityType> disabilityTypes,
        @Size(max = 200) String disabilityOtherText,
        @Size(max = 1000) String adaptationsText,
        Boolean companionAllowed,
        @Size(max = 1000) String healthWarnings,
        Boolean healthReportRequired,
        // Time.
        @NotNull PeriodType periodType,
        LocalDate startDate,
        LocalDate endDate,
        @NotNull @Size(min = 1, max = 21) List<@Valid @NotNull ScheduleSlotRequest> scheduleSlots,
        // Price.
        @NotNull Boolean free,
        @Digits(integer = 8, fraction = 2) @DecimalMax("99999999.99") BigDecimal priceAmount,
        @Size(max = 3) String currency,
        BillingPeriod billingPeriod,
        @Size(max = 300) String priceNotes,
        // The kurum's own discount (İndirim): type and value together, optional last day. Display only.
        DiscountType discountType,
        @Digits(integer = 8, fraction = 2) @DecimalMax("99999999.99") BigDecimal discountValue,
        LocalDate discountEndsAt,
        // Equipment (all answers required) and other fees (names only).
        @NotNull Boolean equipmentNeeded,
        Boolean equipmentProvided,
        Boolean equipmentBuy,
        Boolean equipmentRent,
        @Size(max = 500) String equipmentDescription,
        @Size(max = 200) String equipmentCostNote,
        @NotNull Boolean hasOtherFees,
        @Size(max = 20) List<@NotBlank @Size(max = 80) String> otherFees,
        // Capacity and instructors.
        @Min(1) @Max(100_000) Integer capacity,
        @Min(0) @Max(200) Integer instructorCount,
        @Size(max = 300) String instructorNames) {
}
