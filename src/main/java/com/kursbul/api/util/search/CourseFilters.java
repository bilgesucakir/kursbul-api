package com.kursbul.api.util.search;

import com.kursbul.api.dto.search.CourseSearchRequest;
import com.kursbul.api.dto.search.DeliveryMode;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.service.search.CourseMapService;
import com.kursbul.api.service.search.CourseSearchService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.util.Text;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;

/**
 * The filters of the public course search (doc 04, doc 18) as parameterised SQL conditions. The one place that turns a
 * {@link CourseSearchRequest} into a where-clause, used by the list search ({@link CourseSearchService}) and by the map
 * ({@link CourseMapService}), so both answer the same filters the same way. Conditions are fixed text; every value is a
 * bound parameter. The visibility rules ({@link PublicVisibility}) are added by the queries, not here.
 */
public final class CourseFilters {

    static final int DEFAULT_RADIUS_KM = 10;
    static final int MAX_TEXT_LENGTH = 100;
    private static final int MAX_TOKENS = 6;

    private CourseFilters() {
    }

    /**
     * Adds every filter of the request except sort and paging. {@code tokens} are the folded words of {@code q}
     * ({@link #tokens}); returns the phrase of the words (for the relevance score), or null without text.
     */
    public static String apply(SqlWhere w, CourseSearchRequest r, boolean hasOrigin, List<String> tokens) {
        addCatalogFilters(w, r);
        addPeopleFilters(w, r);
        addScheduleFilters(w, r);
        addPriceAndPeriodFilters(w, r);
        addFlagFilters(w, r);
        addPlaceFilters(w, r, hasOrigin);
        return tokens.isEmpty() ? null : addTextFilter(w, tokens);
    }

    // ---------------------------------------------------------------- validation

    /** True when a point (lat and lng) was sent; lat without lng, or the reverse, is a 400. */
    public static boolean checkLocation(CourseSearchRequest r) {
        if ((r.lat() == null) != (r.lng() == null)) {
            throw bad("LOCATION_INCOMPLETE", "Send both lat and lng, or neither.");
        }
        return r.lat() != null;
    }

    public static void checkRanges(CourseSearchRequest r) {
        if (greater(r.minPrice(), r.maxPrice()) || greater(r.minHoursPerWeek(), r.maxHoursPerWeek())
                || (r.minSessionsPerWeek() != null && r.maxSessionsPerWeek() != null && r.minSessionsPerWeek() > r.maxSessionsPerWeek())
                || (r.dateFrom() != null && r.dateTo() != null && r.dateTo().isBefore(r.dateFrom()))) {
            throw bad("INVALID_RANGE", "A maximum or end value is smaller than its minimum or start value.");
        }
    }

    private static boolean greater(BigDecimal min, BigDecimal max) {
        return min != null && max != null && min.compareTo(max) > 0;
    }

    static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    /** The folded words of the text query (at most 6); empty when blank. Over 100 characters (after trimming) is a 400. */
    public static List<String> tokens(String q) {
        String t = Text.normalizeName(q);
        if (t == null || t.isEmpty()) {
            return List.of();
        }
        if (t.length() > MAX_TEXT_LENGTH) {
            throw bad("VALIDATION_FAILED", "The request is not valid. Check the fields and try again.");
        }
        Set<String> words = new LinkedHashSet<>();
        for (String word : Text.fold(t).split(" ")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words.stream().limit(MAX_TOKENS).toList();
    }

    // ---------------------------------------------------------------- filters

    private static List<String> names(List<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toList();
    }

    private static boolean has(List<?> list) {
        return list != null && !list.isEmpty();
    }

    private static boolean on(Boolean flag) {
        return Boolean.TRUE.equals(flag);
    }

    /**
     * The online / in-person choice: {@code deliveryModes} (when it names exactly one mode) wins over {@code online}.
     * Both modes together are no restriction (null), like sending neither.
     */
    public static Boolean onlineChoice(CourseSearchRequest r) {
        if (has(r.deliveryModes())) {
            Set<DeliveryMode> modes = new LinkedHashSet<>(r.deliveryModes());
            return modes.size() == 1 ? modes.contains(DeliveryMode.ONLINE) : null;
        }
        return r.online();
    }

    private static boolean bothDeliveryModes(CourseSearchRequest r) {
        return has(r.deliveryModes()) && new LinkedHashSet<>(r.deliveryModes()).size() == 2;
    }

    private static void addCatalogFilters(SqlWhere w, CourseSearchRequest r) {
        if (has(r.types())) {
            w.add("c.type in (" + w.bind(names(r.types())) + ")");
        }
        if (has(r.categoryIds())) {
            w.add("b.category_id in (" + w.bind(r.categoryIds()) + ")");
        }
        if (has(r.branchIds())) {
            w.add("c.branch_id in (" + w.bind(r.branchIds()) + ")");
        }
        if (has(r.subBranchIds())) {
            w.add("exists (select 1 from course_sub_branch csb where csb.course_id = c.id and csb.sub_branch_id in ("
                    + w.bind(r.subBranchIds()) + "))");
        }
        if (has(r.lessonFormat())) {
            w.add("c.lesson_format in (" + w.bind(names(r.lessonFormat())) + ")");
        }
        if (has(r.providerTypes())) {
            w.add("p.provider_type in (" + w.bind(names(r.providerTypes())) + ")");
        }
    }

    private static void addPeopleFilters(SqlWhere w, CourseSearchRequest r) {
        // Age OR grade: age fits the courses with an age range, grade fits Egitim. With both, either may match.
        List<String> fits = new ArrayList<>();
        if (r.age() != null) {
            String age = w.bind(r.age());
            fits.add("(c.type <> 'EDUCATION' and c.age_min <= " + age + " and (c.age_max is null or c.age_max >= " + age + "))");
        }
        if (r.grade() != null) {
            String grade = w.bind(r.grade());
            fits.add("(c.type = 'EDUCATION' and (c.all_grade_levels or (c.grade_min <= " + grade + " and c.grade_max >= " + grade + ")))");
        }
        if (!fits.isEmpty()) {
            w.add("(" + String.join(" or ", fits) + ")");
        }
        // Gender is a sports rule: "male" also shows all-gender courses; the other types are not filtered by it.
        if (r.gender() == CourseGender.MALE || r.gender() == CourseGender.FEMALE) {
            w.add("(c.type <> 'SPORTS' or c.gender in ('ALL', " + w.bind(r.gender().name()) + "))");
        }
        if (r.tryoutRequired() != null) {
            w.add("(c.type = 'SPORTS' and c.tryout_required = " + w.bind(r.tryoutRequired()) + ")");
        }
        if (on(r.para())) {
            w.add("(c.type = 'SPORTS' and c.is_para)");
        }
    }

    private static void addScheduleFilters(SqlWhere w, CourseSearchRequest r) {
        if (has(r.days()) || r.startAfter() != null || r.endBefore() != null) {
            StringBuilder s = new StringBuilder("exists (select 1 from course_schedule_slot s where s.course_id = c.id");
            if (has(r.days())) {
                s.append(" and s.day_of_week in (").append(w.bind(r.days())).append(")");
            }
            if (r.startAfter() != null) {
                s.append(" and s.start_time >= ").append(w.bind(r.startAfter()));
            }
            if (r.endBefore() != null) {
                s.append(" and s.end_time <= ").append(w.bind(r.endBefore()));
            }
            w.add(s.append(")").toString());
        }
        if (r.minSessionsPerWeek() != null) {
            w.add("sch.sessions >= " + w.bind(r.minSessionsPerWeek()));
        }
        if (r.maxSessionsPerWeek() != null) {
            w.add("sch.sessions <= " + w.bind(r.maxSessionsPerWeek()));
        }
        if (r.minHoursPerWeek() != null) {
            w.add("sch.hours >= " + w.bind(r.minHoursPerWeek()));
        }
        if (r.maxHoursPerWeek() != null) {
            w.add("sch.hours <= " + w.bind(r.maxHoursPerWeek()));
        }
    }

    private static void addPriceAndPeriodFilters(SqlWhere w, CourseSearchRequest r) {
        if (r.free() != null) {
            w.add(r.free() ? "c.is_free" : "not c.is_free");
        }
        if (on(r.discounted())) {
            w.add(CourseCardQueries.DISCOUNT_ACTIVE); // İndirimli kurslar (doc 18)
        }
        // A course without a comparable monthly price (null) never matches a price bound.
        if (r.minPrice() != null) {
            w.add("(" + CourseCardQueries.MONTHLY_PRICE + ") >= " + w.bind(r.minPrice()));
        }
        if (r.maxPrice() != null) {
            w.add("(" + CourseCardQueries.MONTHLY_PRICE + ") <= " + w.bind(r.maxPrice()));
        }
        if (has(r.periodTypes())) {
            w.add("c.period_type in (" + w.bind(names(r.periodTypes())) + ")");
        }
        if (r.dateFrom() != null || r.dateTo() != null) {
            // All-year courses run in every period; the others when their dates overlap the asked dates.
            StringBuilder s = new StringBuilder("(c.period_type = 'ALL_YEAR' or (");
            List<String> parts = new ArrayList<>();
            if (r.dateTo() != null) {
                parts.add("c.start_date <= " + w.bind(r.dateTo()));
            }
            if (r.dateFrom() != null) {
                parts.add("c.end_date >= " + w.bind(r.dateFrom()));
            }
            w.add(s.append(String.join(" and ", parts)).append("))").toString());
        }
    }

    private static void addFlagFilters(SqlWhere w, CourseSearchRequest r) {
        if (on(r.freeTrial())) {
            w.add("c.free_trial");
        }
        if (on(r.acceptingApplications())) {
            w.add("c.accepting_applications");
        }
        if (on(r.openToDisabilities())) {
            w.add("c.disability_approach <> 'STANDARD'");
        }
        if (has(r.disabilityTypes())) {
            w.add("exists (select 1 from course_disability_type cdt where cdt.course_id = c.id and cdt.disability_type in ("
                    + w.bind(names(r.disabilityTypes())) + "))");
        }
        if (r.disabilityApproach() != null) {
            w.add("c.disability_approach = " + w.bind(r.disabilityApproach().name()));
        }
        if (on(r.wheelchairAccessible())) {
            w.add("exists (select 1 from location_accessibility la where la.location_id = c.location_id "
                    + "and la.feature = 'STEP_FREE_ACCESS' and la.available)");
        }
        if (has(r.accessibilityFeatures())) {
            // Every chosen feature is needed (AND): someone who ticks "lift" and "toilet" needs both.
            for (String feature : new LinkedHashSet<>(names(r.accessibilityFeatures()))) {
                w.add("exists (select 1 from location_accessibility la where la.location_id = c.location_id and la.feature = "
                        + w.bind(feature) + " and la.available)");
            }
        }
        if (r.equipment() != null) {
            switch (r.equipment()) {
                case NONE_NEEDED -> w.add("not c.equipment_needed");
                case PROVIDED -> w.add("(c.equipment_needed and coalesce(c.equipment_provided, false))");
                case RENTAL -> w.add("coalesce(c.equipment_rent, false)");
            }
        }
        if (on(r.noExtraFees())) {
            w.add("not c.has_other_fees");
        }
    }

    /**
     * Location (doc 04). {@code online=true} alone means "only online courses" and replaces every place condition;
     * {@code online=false} leaves online courses out ("in person") and keeps the place conditions.
     * Otherwise, with a place condition, a course matches by its venue (near me: within the radius; chosen place:
     * district / city / neighbourhood), or, for "at the client's home" and "outdoors" courses of a provider that
     * lists service areas, by those districts (chosen place only). Online and "to be agreed" courses are left out
     * unless {@code includeOnline=true}.
     */
    private static void addPlaceFilters(SqlWhere w, CourseSearchRequest r, boolean hasOrigin) {
        Boolean online = onlineChoice(r);
        if (on(online)) {
            w.add("c.location_mode = 'ONLINE'");
            return;
        }
        if (Boolean.FALSE.equals(online)) {
            // "In person": online courses are left out (also when includeOnline asks for them); place conditions still apply.
            w.add("c.location_mode <> 'ONLINE'");
        }
        boolean chosenPlace = r.cityId() != null || r.districtId() != null || r.neighborhoodId() != null;
        if (!hasOrigin && !chosenPlace) {
            return;
        }
        List<String> venue = new ArrayList<>();
        venue.add("c.location_mode = 'VENUE'");
        if (hasOrigin) {
            double radiusKm = r.radiusKm() == null ? DEFAULT_RADIUS_KM : r.radiusKm().doubleValue();
            venue.add("ST_DWithin(l.geo, " + CourseCardQueries.originPoint() + ", " + w.bind(radiusKm * 1000) + ")");
        }
        if (r.neighborhoodId() != null) {
            venue.add("l.neighborhood_id = " + w.bind(r.neighborhoodId()));
        }
        if (r.districtId() != null) {
            venue.add("l.district_id = " + w.bind(r.districtId()));
        }
        if (r.cityId() != null) {
            venue.add("d.city_id = " + w.bind(r.cityId()));
        }
        List<String> options = new ArrayList<>();
        options.add("(" + String.join(" and ", venue) + ")");
        if (!hasOrigin && r.neighborhoodId() == null) {
            StringBuilder area = new StringBuilder("(c.location_mode in ('CLIENT_HOME', 'OUTDOORS') and exists (select 1 from "
                    + "provider_service_area sa join district sd on sd.id = sa.district_id where sa.provider_id = c.provider_id");
            if (r.districtId() != null) {
                area.append(" and sa.district_id = ").append(w.bind(r.districtId()));
            }
            if (r.cityId() != null) {
                area.append(" and sd.city_id = ").append(w.bind(r.cityId()));
            }
            options.add(area.append("))").toString());
        }
        if (on(r.includeOnline()) || bothDeliveryModes(r)) {
            options.add("c.location_mode in ('ONLINE', 'TO_BE_AGREED')");
        }
        w.add("(" + String.join(" or ", options) + ")");
    }

    /** Every word must match the course name, its custom branch name, the provider name, a branch, sub-branch or alias. */
    private static String addTextFilter(SqlWhere w, List<String> tokens) {
        for (String token : tokens) {
            String like = w.bind("%" + Text.escapeLike(token) + "%");
            w.add("(" + matchAnywhere(like) + ")");
        }
        return String.join(" ", tokens);
    }

    private static String matchAnywhere(String like) {
        return "fold_tr(c.name) like " + like + " escape '\\' "
                + "or fold_tr(c.custom_branch_name) like " + like + " escape '\\' "
                + "or fold_tr(p.name) like " + like + " escape '\\' "
                + "or fold_tr(b.name_tr) like " + like + " escape '\\' "
                + "or fold_tr(b.name_en) like " + like + " escape '\\' "
                + "or " + subBranchOrAliasMatch(like);
    }

    public static String subBranchOrAliasMatch(String like) {
        return "exists (select 1 from course_sub_branch csb join sub_branch sb on sb.id = csb.sub_branch_id "
                + "where csb.course_id = c.id and (fold_tr(sb.name_tr) like " + like + " escape '\\' or fold_tr(sb.name_en) like " + like + " escape '\\')) "
                + "or exists (select 1 from branch_alias ba where ba.branch_id = c.branch_id and fold_tr(ba.alias) like " + like + " escape '\\' "
                + "and (ba.sub_branch_id is null or ba.sub_branch_id in (select csb2.sub_branch_id from course_sub_branch csb2 where csb2.course_id = c.id)))";
    }
}
