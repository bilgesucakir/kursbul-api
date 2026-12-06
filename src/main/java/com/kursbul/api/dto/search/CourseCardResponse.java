package com.kursbul.api.dto.search;

import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.dto.course.ScheduleSlotResponse;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The result card of a public course (doc 04 "Result cards", doc 18). Public data only: no street address, no
 * coordinates, no contact data, no account ids, no internal fields (status, version).
 *
 * @param distanceKm   straight-line distance to the searched point, rounded to 0.1 km; null without lat / lng or without a venue
 * @param monthlyPrice price converted to a monthly figure (doc 18), null when free or when no conversion is possible
 * @param exactVenue  label, address and map point, only when the provider chose to show the exact address (else null)
 * @param gender       only for SPORTS courses, null for the other types
 * @param thumbnailUrl the small (320 px) file of the first course photo, or null without a photo (doc 25)
 */
public record CourseCardResponse(
        UUID id,
        String name,
        CourseType type,
        LessonFormat lessonFormat,
        ProviderRef provider,
        NamedRefResponse branch,
        String customBranchName,
        List<NamedRefResponse> subBranches,
        LocationMode locationMode,
        boolean online,
        String cityName,
        String districtName,
        String neighborhoodName,
        ExactVenueResponse exactVenue,
        BigDecimal distanceKm,
        Short ageMin,
        Short ageMax,
        Short gradeMin,
        Short gradeMax,
        boolean allGradeLevels,
        CourseGender gender,
        List<ScheduleSlotResponse> schedule,
        int sessionsPerWeek,
        BigDecimal hoursPerWeek,
        boolean free,
        BigDecimal priceAmount,
        String currency,
        BillingPeriod billingPeriod,
        BigDecimal monthlyPrice,
        PeriodType periodType,
        LocalDate startDate,
        LocalDate endDate,
        Integer capacity,
        boolean acceptingApplications,
        CourseLevel level,
        Badges badges,
        Instant publishedAt,
        String thumbnailUrl) {

    /** The provider of the course, as much as a card needs. */
    public record ProviderRef(UUID id, String name, ProviderType type) {
    }

    /** The badges of a card. {@code inclusive} is true for INCLUSIVE and DISABILITY_SPECIFIC courses. */
    public record Badges(boolean tryoutRequired, boolean freeTrial, boolean para, boolean inclusive,
                         CourseDisabilityApproach disabilityApproach, boolean wheelchairAccessible, boolean healthWarning) {
    }
}
