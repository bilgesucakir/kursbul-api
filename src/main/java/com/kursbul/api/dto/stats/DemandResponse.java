package com.kursbul.api.dto.stats;

import com.kursbul.api.entity.stats.enums.AgeBand;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Demand insights (doc 10 section 1): anonymous search data of the districts where the provider has a venue or a service
 * area. Every count is a {@link PrivateCount} (fewer than 5 searches are hidden). No grand totals are returned, so a hidden
 * value cannot be worked out by subtraction. One search for several branches counts once for each branch.
 */
public record DemandResponse(PeriodResponse period, List<DistrictRef> districts, List<BranchDemand> topBranches, List<AgeBandDemand> ageBands,
                             List<UnmetDemand> unmetDemand, List<DayDemand> peakDays, Accessibility accessibility,
                             List<PriceContext> priceContext) {

    public record DistrictRef(int id, String name, String cityName) {
    }

    public record BranchDemand(int branchId, String name, PrivateCount searches) {
    }

    /** {@code ANY} = searches without an age. */
    public record AgeBandDemand(AgeBand ageBand, PrivateCount searches) {
    }

    /**
     * A branch in a district where searches found nothing or almost nothing ({@code averageResults} 2 or less): the
     * searches, how many found no course, and the average number found. All hidden (null) when fewer than 5 searches.
     * The numbers include searches with many other filters, so they show interest, not proof that nothing exists.
     */
    public record UnmetDemand(int branchId, String branchName, int districtId, String districtName, PrivateCount searches,
                              PrivateCount zeroResultSearches, BigDecimal averageResults) {
    }

    /** 1 = Monday ... 7 = Sunday. Hours are not available (the raw search log is kept for days only). */
    public record DayDemand(int dayOfWeek, PrivateCount searches) {
    }

    /** {@code sharePercent} is null while {@code searchesWithDisabilityFilter} is hidden. */
    public record Accessibility(PrivateCount searchesWithDisabilityFilter, BigDecimal sharePercent) {
    }

    /**
     * The provider's published venue course against the average of the other providers' public courses of the same
     * branch in the same district (monthly price). {@code hidden} when fewer than 5 other courses: then the average and
     * the count are null.
     */
    public record PriceContext(UUID courseId, String courseName, int branchId, String branchName, int districtId, String districtName,
                               BigDecimal monthlyPrice, BigDecimal averageMonthlyPrice, Long comparableCourses, boolean hidden) {
    }
}
