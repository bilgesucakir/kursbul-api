package com.kursbul.api.dto.course;

import com.kursbul.api.dto.image.ImageResponse;
import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.DiscountType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A course as the provider's managers see it (doc 16). {@code photos} are the course photos in order (doc 25). {@code sessionsPerWeek} and {@code hoursPerWeek} are derived from
 * the schedule. Entities are never returned.
 */
public record CourseResponse(
        UUID id,
        int version,
        UUID providerId,
        CourseStatus status,
        CourseType type,
        LessonFormat lessonFormat,
        String name,
        String description,
        NamedRefResponse branch,
        String customBranchName,
        List<NamedRefResponse> subBranches,
        boolean para,
        LocationMode locationMode,
        UUID locationId,
        CourseGender gender,
        Short ageMin,
        Short ageMax,
        Short gradeMin,
        Short gradeMax,
        boolean allGradeLevels,
        CourseLevel level,
        boolean tryoutRequired,
        boolean freeTrial,
        CourseDisabilityApproach disabilityApproach,
        List<DisabilityType> disabilityTypes,
        String disabilityOtherText,
        String adaptationsText,
        Boolean companionAllowed,
        String healthWarnings,
        boolean healthReportRequired,
        PeriodType periodType,
        LocalDate startDate,
        LocalDate endDate,
        List<ScheduleSlotResponse> scheduleSlots,
        int sessionsPerWeek,
        double hoursPerWeek,
        boolean free,
        BigDecimal priceAmount,
        String currency,
        BillingPeriod billingPeriod,
        String priceNotes,
        DiscountType discountType,
        BigDecimal discountValue,
        LocalDate discountEndsAt,
        BigDecimal discountedPriceAmount,
        boolean hasActiveDiscount,
        boolean equipmentNeeded,
        boolean equipmentProvided,
        boolean equipmentBuy,
        boolean equipmentRent,
        String equipmentDescription,
        String equipmentCostNote,
        boolean hasOtherFees,
        List<String> otherFees,
        Integer capacity,
        boolean acceptingApplications,
        Short instructorCount,
        String instructorNames,
        boolean onAdminHold,
        String adminHoldNote,
        List<ImageResponse> photos,
        Instant publishedAt,
        Instant createdAt,
        Instant updatedAt) {
}
