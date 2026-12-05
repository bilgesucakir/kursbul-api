package com.kursbul.api.dto.stats;

import java.util.List;

/**
 * Who applies, aggregate only (doc 10 sections 1 and 3). Cohort: applications submitted in the period, any status.
 * No names, no ids. See {@code StatsPrivacy} for the minimum group size of 5.
 *
 * @param ageDistribution   age at the time of applying, courses that are not Eğitim; null when there are none in scope
 * @param gradeDistribution grade, Eğitim courses; null when there are none in scope
 * @param genderSplit       sports courses only; null when there are none in scope
 * @param supportNeeds      all types: how many applicants said they have support needs (a count only)
 */
public record WhoAppliesResponse(PeriodResponse period, Distribution ageDistribution, Distribution gradeDistribution, GenderSplit genderSplit,
                                 SupportNeeds supportNeeds) {

    /** Buckets are ranges after merging small ones (age 6-9 and 10-12 may appear as one 6-12 bucket). */
    public record Distribution(PrivateCount total, List<PrivateBucket> buckets) {
    }

    public record GenderSplit(PrivateCount total, PrivateCount male, PrivateCount female) {
    }

    public record SupportNeeds(PrivateCount applicants, PrivateCount withSupportNeeds) {
    }
}
