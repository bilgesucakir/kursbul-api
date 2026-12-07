package com.kursbul.api.dto.course;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** One row of the provider's course list (doc 16). The full course comes from {@code GET .../courses/{courseId}}. */
public record CourseSummaryResponse(
        UUID id,
        int version,
        CourseStatus status,
        CourseType type,
        LessonFormat lessonFormat,
        String name,
        NamedRefResponse branch,
        String customBranchName,
        LocationMode locationMode,
        Short ageMin,
        Short ageMax,
        Short gradeMin,
        Short gradeMax,
        boolean allGradeLevels,
        boolean free,
        BigDecimal priceAmount,
        String currency,
        BillingPeriod billingPeriod,
        BigDecimal discountedPriceAmount,
        boolean hasActiveDiscount,
        boolean acceptingApplications,
        Instant publishedAt,
        Instant updatedAt) {
}
