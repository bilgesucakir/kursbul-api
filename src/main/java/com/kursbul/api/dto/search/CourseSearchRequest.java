package com.kursbul.api.dto.search;

import com.kursbul.api.entity.common.enums.DisabilityType;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.location.enums.AccessibilityFeature;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * The query string of {@code GET /api/v1/courses/search} (doc 18). Every parameter is optional. Lists are given as a
 * repeated parameter ({@code types=ART&types=MUSIC}) or comma separated ({@code types=ART,MUSIC}). Different filters
 * combine with AND, values inside one list with OR (except {@code accessibilityFeatures}, see doc 18).
 * Toggles ({@code Boolean}) only filter when true; {@code false} is the same as not sending them (except
 * {@code tryoutRequired}, a yes / no choice). Parameters this record does not know are ignored.
 */
public record CourseSearchRequest(
        String q,
        @Size(max = 10) List<CourseType> types,
        @Size(max = 50) List<Integer> categoryIds,
        @Size(max = 50) List<Integer> branchIds,
        @Size(max = 50) List<Integer> subBranchIds,
        @Size(max = 2) List<LessonFormat> lessonFormat,
        @Min(0) @Max(120) Integer age,
        @Min(1) @Max(13) Integer grade,
        CourseGender gender,
        @Size(max = 7) List<@Min(1) @Max(7) Integer> days,
        @DateTimeFormat(pattern = "HH:mm") LocalTime startAfter,
        @DateTimeFormat(pattern = "HH:mm") LocalTime endBefore,
        @Min(0) @Max(21) Integer minSessionsPerWeek,
        @Min(0) @Max(21) Integer maxSessionsPerWeek,
        @DecimalMin("0") @DecimalMax("168") BigDecimal minHoursPerWeek,
        @DecimalMin("0") @DecimalMax("168") BigDecimal maxHoursPerWeek,
        Boolean free,
        Boolean discounted,
        @DecimalMin("0") @DecimalMax("99999999") BigDecimal minPrice,
        @DecimalMin("0") @DecimalMax("99999999") BigDecimal maxPrice,
        @Size(max = 3) List<PeriodType> periodTypes,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
        Boolean para,
        Boolean freeTrial,
        Boolean acceptingApplications,
        Boolean tryoutRequired,
        @Size(max = 4) List<ProviderType> providerTypes,
        Boolean openToDisabilities,
        @Size(max = 6) List<DisabilityType> disabilityTypes,
        CourseDisabilityApproach disabilityApproach,
        Boolean wheelchairAccessible,
        @Size(max = 5) List<AccessibilityFeature> accessibilityFeatures,
        EquipmentFilter equipment,
        Boolean noExtraFees,
        Boolean online,
        @Size(max = 2) List<DeliveryMode> deliveryModes,
        Boolean includeOnline,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal lat,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal lng,
        @DecimalMin("0.1") @DecimalMax("50") BigDecimal radiusKm,
        Integer cityId,
        Integer districtId,
        Integer neighborhoodId,
        SearchSort sort,
        @Min(0) @Max(10000) Integer page,
        @Min(1) @Max(50) Integer size) {
}
