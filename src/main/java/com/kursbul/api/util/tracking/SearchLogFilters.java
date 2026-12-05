package com.kursbul.api.util.tracking;

import com.kursbul.api.dto.search.CourseSearchRequest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What a search leaves in {@code search_log.filters} (doc 22). Only the names and values of the non-personal filters that
 * were used. Never stored: the text {@code q} (free text can hold anything, so only {@code hadText} is kept), the point
 * ({@code lat}, {@code lng}; only {@code nearMe: true}), the neighbourhood, paging. The place is stored in the
 * {@code city_id} and {@code district_id} columns, the branch ids in {@code branch_ids}, age and gender in their columns.
 */
public final class SearchLogFilters {

    private SearchLogFilters() {
    }

    public static Map<String, Object> of(CourseSearchRequest r, boolean hadText) {
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("hadText", hadText);
        if (r.lat() != null && r.lng() != null) {
            f.put("nearMe", true);
        }
        names(f, "types", r.types());
        ids(f, "categoryIds", r.categoryIds());
        ids(f, "subBranchIds", r.subBranchIds());
        if (r.lessonFormat() != null) {
            f.put("lessonFormat", r.lessonFormat().name());
        }
        put(f, "grade", r.grade());
        ids(f, "days", r.days());
        put(f, "startAfter", r.startAfter() == null ? null : r.startAfter().toString());
        put(f, "endBefore", r.endBefore() == null ? null : r.endBefore().toString());
        put(f, "minSessionsPerWeek", r.minSessionsPerWeek());
        put(f, "maxSessionsPerWeek", r.maxSessionsPerWeek());
        put(f, "minHoursPerWeek", r.minHoursPerWeek());
        put(f, "maxHoursPerWeek", r.maxHoursPerWeek());
        put(f, "free", r.free());
        put(f, "minPrice", r.minPrice());
        put(f, "maxPrice", r.maxPrice());
        names(f, "periodTypes", r.periodTypes());
        put(f, "dateFrom", r.dateFrom() == null ? null : r.dateFrom().toString());
        put(f, "dateTo", r.dateTo() == null ? null : r.dateTo().toString());
        flag(f, "para", r.para());
        flag(f, "freeTrial", r.freeTrial());
        flag(f, "acceptingApplications", r.acceptingApplications());
        put(f, "tryoutRequired", r.tryoutRequired());
        names(f, "providerTypes", r.providerTypes());
        flag(f, "openToDisabilities", r.openToDisabilities());
        names(f, "disabilityTypes", r.disabilityTypes());
        if (r.disabilityApproach() != null) {
            f.put("disabilityApproach", r.disabilityApproach().name());
        }
        flag(f, "wheelchairAccessible", r.wheelchairAccessible());
        names(f, "accessibilityFeatures", r.accessibilityFeatures());
        if (r.equipment() != null) {
            f.put("equipment", r.equipment().name());
        }
        flag(f, "noExtraFees", r.noExtraFees());
        flag(f, "online", r.online());
        flag(f, "includeOnline", r.includeOnline());
        put(f, "radiusKm", r.radiusKm());
        if (r.sort() != null) {
            f.put("sort", r.sort().name());
        }
        f.put("disabilityFilter", usedDisabilityFilter(r));
        return f;
    }

    /** Any filter about disabilities or accessibility (doc 10: "how often disability filters are used in the area"). */
    static boolean usedDisabilityFilter(CourseSearchRequest r) {
        return Boolean.TRUE.equals(r.openToDisabilities()) || Boolean.TRUE.equals(r.wheelchairAccessible())
                || r.disabilityApproach() != null || has(r.disabilityTypes()) || has(r.accessibilityFeatures());
    }

    private static boolean has(List<?> list) {
        return list != null && !list.isEmpty();
    }

    private static void put(Map<String, Object> f, String key, Object value) {
        if (value != null) {
            f.put(key, value);
        }
    }

    /** A toggle: only stored when switched on (false is the same as not sending it). */
    private static void flag(Map<String, Object> f, String key, Boolean value) {
        if (Boolean.TRUE.equals(value)) {
            f.put(key, true);
        }
    }

    private static void names(Map<String, Object> f, String key, List<? extends Enum<?>> values) {
        if (has(values)) {
            f.put(key, values.stream().map(Enum::name).toList());
        }
    }

    private static void ids(Map<String, Object> f, String key, List<Integer> values) {
        if (has(values)) {
            f.put(key, List.copyOf(values));
        }
    }
}
