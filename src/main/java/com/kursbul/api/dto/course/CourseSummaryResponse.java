package com.kursbul.api.dto.course;

import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.reference.enums.CourseType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row of the provider's course list (doc 16). The full course comes from {@code GET .../courses/{courseId}}.
 * {@code onAdminHold} / {@code adminHoldNote}: the admin hold of the course (doc 23). {@code newApplicationCount}: applications to the course
 * that no manager has opened yet (the "new" badge of doc 19, any status). {@code pendingJoinCount}: pending course joins that have not run out
 * (doc 31). Both counts come from one grouped query per page.
 */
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
        boolean onAdminHold,
        String adminHoldNote,
        long newApplicationCount,
        long pendingJoinCount,
        Instant publishedAt,
        Instant updatedAt) {
}
