package com.kursbul.api.service.search.support;

import com.kursbul.api.dto.course.NamedRefResponse;
import com.kursbul.api.dto.course.ScheduleSlotResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.dto.search.ExactVenueResponse;
import com.kursbul.api.entity.course.enums.BillingPeriod;
import com.kursbul.api.entity.course.enums.CourseDisabilityApproach;
import com.kursbul.api.entity.course.enums.CourseGender;
import com.kursbul.api.entity.course.enums.CourseLevel;
import com.kursbul.api.entity.course.enums.DiscountType;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.course.enums.LocationMode;
import com.kursbul.api.entity.course.enums.PeriodType;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.util.search.PublicVisibility;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Loads public course cards with a bounded number of queries (doc 18): one for the cards (course, provider, venue
 * place, branch, price, schedule totals), one for the sub-branches and one for the schedule slots of the whole page,
 * never one per course. All values are bound parameters; the SQL text is built only from the fixed fragments in this
 * package. {@link PublicVisibilitySql#coursePublic()} is always part of the query.
 */
@Component
public class CourseCardQueries {

    /** Weeks per month used for the monthly-equivalent price (52 / 12). */
    static final String WEEKS_PER_MONTH = "(52.0 / 12)";
    /** Days per month used to turn a start and end date into months (365.25 / 12). */
    static final String DAYS_PER_MONTH = "(365.25 / 12)";

    /**
     * A discount (İndirim, doc 16) is active while it is set and its last day, an Istanbul calendar day, has not passed. Needs the alias {@code c}.
     * The same rule as {@code CourseRules.isDiscountActive}. Display only: Kursbul takes no payment.
     */
    public static final String DISCOUNT_ACTIVE = "(c.discount_type is not null and (c.discount_ends_at is null "
            + "or c.discount_ends_at >= cast((now() at time zone 'Europe/Istanbul') as date)))";
    /** The price after the discount, 2 decimals, same billing period (percent rounded half up, like {@code CourseRules.discountedPrice}). */
    public static final String DISCOUNTED_PRICE = "(case when c.discount_type = 'PERCENT' then round(c.price_amount * (100 - c.discount_value) / 100, 2) "
            + "else c.price_amount - c.discount_value end)";
    /** The price a user pays while looking at the card: the discounted price while a discount is active, else the real price. */
    public static final String EFFECTIVE_PRICE = "(case when " + DISCOUNT_ACTIVE + " then " + DISCOUNTED_PRICE + " else c.price_amount end)";

    /**
     * Monthly-equivalent price (doc 18). Needs the aliases {@code c} (course) and {@code sch} (weekly totals).
     * Uses {@link #EFFECTIVE_PRICE}: while a discount is active the discounted price is converted, so the price filters, the price sort and
     * the card all see the figure the user would pay.
     * Free = 0. MONTHLY as is, YEARLY / 12, PER_SESSION x sessions per week x 52/12; PER_TERM and ONE_TIME are spread
     * over the months between start and end date (at least 1 month); without dates (all-year courses) there is no
     * conversion and the result is null.
     */
    public static final String MONTHLY_PRICE = "case "
            + "when c.is_free then 0 "
            + "when c.billing_period = 'MONTHLY' then " + EFFECTIVE_PRICE + " "
            + "when c.billing_period = 'YEARLY' then " + EFFECTIVE_PRICE + " / 12 "
            + "when c.billing_period = 'PER_SESSION' then " + EFFECTIVE_PRICE + " * sch.sessions * " + WEEKS_PER_MONTH + " "
            + "when c.billing_period in ('PER_TERM', 'ONE_TIME') and c.start_date is not null and c.end_date is not null "
            + "then " + EFFECTIVE_PRICE + " / greatest(1, (c.end_date - c.start_date + 1) / " + DAYS_PER_MONTH + ") "
            + "end";

    /** FROM and joins shared by the card, count and filter queries. */
    public static final String FROM = " from course c "
            + "join provider p on p.id = c.provider_id "
            + "left join location l on l.id = c.location_id "
            + "left join district d on d.id = l.district_id "
            + "left join city ci on ci.id = d.city_id "
            + "left join neighborhood nb on nb.id = l.neighborhood_id "
            + "left join branch b on b.id = c.branch_id "
            + "left join lateral (select count(*) as sessions, "
            + "coalesce(sum(extract(epoch from (s.end_time - s.start_time))) / 3600, 0) as hours "
            + "from course_schedule_slot s where s.course_id = c.id) sch on true ";

    /** The first photo of the course (its base key), one scalar sub-select per row of the page: no N+1 (doc 25). */
    public static final String THUMB_KEY_COLUMN = "(select i.base_key from image i where i.course_id = c.id and i.kind = 'COURSE_PHOTO' "
            + "order by i.position, i.created_at, i.id limit 1) as thumb_key";

    private static final String CARD_COLUMNS = "select c.id, c.name, c.type, c.lesson_format, c.branch_id, b.slug as b_slug, "
            + "b.name_tr as b_name_tr, b.name_en as b_name_en, c.custom_branch_name, c.location_mode, "
            + "ci.id as city_id, ci.name as city_name, d.name as district_name, nb.name as neighborhood_name, "
            + "case when l.show_exact_address then l.label end as x_label, case when l.show_exact_address then l.address_line end as x_address, "
            + "l.show_exact_address as x_shown, case when l.show_exact_address and l.has_coordinates then ST_Y(cast(l.geo as geometry)) end as x_lat, case when l.show_exact_address and l.has_coordinates then ST_X(cast(l.geo as geometry)) end as x_lon, "
            + "c.age_min, c.age_max, c.grade_min, c.grade_max, c.all_grade_levels, c.gender, "
            + "sch.sessions, round(cast(sch.hours as numeric), 2) as hours, "
            + "c.is_free, c.price_amount, c.currency, c.billing_period, round(cast(" + MONTHLY_PRICE + " as numeric), 2) as monthly, "
            + DISCOUNT_ACTIVE + " as discount_active, c.discount_type, c.discount_value, " + DISCOUNTED_PRICE + " as discounted_price, c.discount_ends_at, "
            + "c.period_type, c.start_date, c.end_date, c.capacity, c.accepting_applications, c.level, "
            + "c.tryout_required, c.free_trial, c.is_para, c.disability_approach, "
            + "(c.health_warnings is not null and btrim(c.health_warnings) <> '') as health_warning, "
            + "exists (select 1 from location_accessibility la where la.location_id = c.location_id "
            + "and la.feature = 'STEP_FREE_ACCESS' and la.available) as wheelchair, "
            + "c.published_at, p.id as provider_id, p.name as provider_name, p.provider_type, " + THUMB_KEY_COLUMN + ", ";

    private final NamedParameterJdbcTemplate jdbc;
    private final ImageViews images;
    private final PublicVisibilitySql publicSql;

    CourseCardQueries(NamedParameterJdbcTemplate jdbc, ImageViews images, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.jdbc = jdbc;
        this.images = images;
    }

    /** The public address of the small file of a course photo, or null. */
    public String thumbnailUrl(String baseKey) {
        return images.thumbnailUrl(baseKey);
    }

    public NamedParameterJdbcTemplate jdbc() {
        return jdbc;
    }

    /** SQL for the distance column: km rounded to 0.1, or null (no origin, or no venue). Binds :lat and :lng when given. */
    static String distanceColumn(boolean hasOrigin) {
        return hasOrigin
                ? "case when l.geo is not null then round(cast(ST_Distance(l.geo, " + originPoint() + ") / 1000.0 as numeric), 1) end"
                : "cast(null as numeric)";
    }

    public static String originPoint() {
        return "cast(ST_SetSRID(ST_MakePoint(:lng, :lat), 4326) as geography)";
    }

    /**
     * The cards of one page. {@code extraWhere} may be empty or start with " and "; {@code orderBy} is one of the fixed
     * strings of the callers (never user text).
     *
     * @param scoreSql SQL of the relevance score column (a number), "0" when unused
     */
    public List<CourseCardResponse> fetch(String extraWhere, String scoreSql, boolean hasOrigin, String orderBy, MapSqlParameterSource params,
                                   int limit, long offset) {
        String sql = CARD_COLUMNS + distanceColumn(hasOrigin) + " as dist, " + scoreSql + " as score"
                + FROM + "where " + publicSql.coursePublic() + extraWhere + " order by " + orderBy
                + " limit :limit offset :offset";
        params.addValue("limit", limit);
        params.addValue("offset", offset);
        List<CardRow> rows = jdbc.query(sql, params, (rs, i) -> CardRow.read(rs));
        return assemble(rows);
    }

    public long count(String extraWhere, MapSqlParameterSource params) {
        Long n = jdbc.queryForObject("select count(*)" + FROM + "where " + publicSql.coursePublic() + extraWhere, params, Long.class);
        return n == null ? 0 : n;
    }

    private List<CourseCardResponse> assemble(List<CardRow> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = rows.stream().map(r -> r.id).toList();
        MapSqlParameterSource p = new MapSqlParameterSource("ids", ids);

        Map<UUID, List<NamedRefResponse>> subs = new HashMap<>();
        jdbc.query("select csb.course_id, sb.id, sb.slug, sb.name_tr, sb.name_en from course_sub_branch csb "
                + "join sub_branch sb on sb.id = csb.sub_branch_id where csb.course_id in (:ids) order by sb.name_tr, sb.id", p, rs -> {
            subs.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new ArrayList<>())
                    .add(new NamedRefResponse(rs.getInt("id"), rs.getString("slug"), rs.getString("name_tr"), rs.getString("name_en")));
        });
        Map<UUID, List<ScheduleSlotResponse>> slots = new HashMap<>();
        jdbc.query("select course_id, day_of_week, start_time, end_time from course_schedule_slot where course_id in (:ids) "
                + "order by day_of_week, start_time", p, rs -> {
            slots.computeIfAbsent(rs.getObject("course_id", UUID.class), k -> new ArrayList<>())
                    .add(new ScheduleSlotResponse(rs.getInt("day_of_week"), rs.getObject("start_time", LocalTime.class),
                            rs.getObject("end_time", LocalTime.class)));
        });

        List<CourseCardResponse> cards = new ArrayList<>(rows.size());
        for (CardRow r : rows) {
            cards.add(r.toCard(subs.getOrDefault(r.id, List.of()), slots.getOrDefault(r.id, List.of()), images.thumbnailUrl(r.thumbKey)));
        }
        return cards;
    }

    /** Raw columns of one card row. */
    private static final class CardRow {
        UUID id;
        String name;
        CourseType type;
        LessonFormat lessonFormat;
        NamedRefResponse branch;
        String customBranchName;
        LocationMode locationMode;
        String cityName;
        String districtName;
        String neighborhoodName;
        ExactVenueResponse exactVenue;
        BigDecimal distanceKm;
        Short ageMin;
        Short ageMax;
        Short gradeMin;
        Short gradeMax;
        boolean allGradeLevels;
        CourseGender gender;
        int sessions;
        BigDecimal hours;
        boolean free;
        BigDecimal priceAmount;
        String currency;
        BillingPeriod billingPeriod;
        BigDecimal monthly;
        boolean discountActive;
        DiscountType discountType;
        BigDecimal discountValue;
        BigDecimal discountedPrice;
        LocalDate discountEndsAt;
        PeriodType periodType;
        LocalDate startDate;
        LocalDate endDate;
        Integer capacity;
        boolean accepting;
        CourseLevel level;
        boolean tryout;
        boolean freeTrial;
        boolean para;
        CourseDisabilityApproach approach;
        boolean healthWarning;
        boolean wheelchair;
        java.time.Instant publishedAt;
        String thumbKey;
        CourseCardResponse.ProviderRef provider;

        static CardRow read(ResultSet rs) throws SQLException {
            CardRow r = new CardRow();
            r.id = rs.getObject("id", UUID.class);
            r.name = rs.getString("name");
            r.type = CourseType.valueOf(rs.getString("type"));
            r.lessonFormat = LessonFormat.valueOf(rs.getString("lesson_format"));
            int branchId = rs.getInt("branch_id");
            r.branch = rs.wasNull() ? null : new NamedRefResponse(branchId, rs.getString("b_slug"), rs.getString("b_name_tr"), rs.getString("b_name_en"));
            r.customBranchName = rs.getString("custom_branch_name");
            r.locationMode = LocationMode.valueOf(rs.getString("location_mode"));
            r.cityName = rs.getString("city_name");
            r.districtName = rs.getString("district_name");
            r.neighborhoodName = rs.getString("neighborhood_name");
            if (rs.getBoolean("x_shown")) {
                // Label and address whenever the venue shows them; the point only for a real pin (an old row has none).
                double xLat = rs.getDouble("x_lat");
                Double lat = rs.wasNull() ? null : xLat;
                double xLon = rs.getDouble("x_lon");
                Double lon = rs.wasNull() ? null : xLon;
                r.exactVenue = new ExactVenueResponse(rs.getString("x_label"), rs.getString("x_address"), lat, lon);
            }
            BigDecimal dist = rs.getBigDecimal("dist");
            r.distanceKm = dist == null ? null : dist.setScale(1, RoundingMode.HALF_UP);
            r.ageMin = shortOrNull(rs, "age_min");
            r.ageMax = shortOrNull(rs, "age_max");
            r.gradeMin = shortOrNull(rs, "grade_min");
            r.gradeMax = shortOrNull(rs, "grade_max");
            r.allGradeLevels = rs.getBoolean("all_grade_levels");
            r.gender = r.type == CourseType.SPORTS ? CourseGender.valueOf(rs.getString("gender")) : null;
            r.sessions = rs.getInt("sessions");
            r.hours = rs.getBigDecimal("hours");
            r.free = rs.getBoolean("is_free");
            r.priceAmount = rs.getBigDecimal("price_amount");
            r.currency = rs.getString("currency");
            String bp = rs.getString("billing_period");
            r.billingPeriod = bp == null ? null : BillingPeriod.valueOf(bp);
            r.monthly = r.free ? null : rs.getBigDecimal("monthly");
            // A discount that ended is not shown (doc 18): the card has the real price only.
            r.discountActive = !r.free && rs.getBoolean("discount_active");
            if (r.discountActive) {
                r.discountType = DiscountType.valueOf(rs.getString("discount_type"));
                r.discountValue = rs.getBigDecimal("discount_value");
                r.discountedPrice = rs.getBigDecimal("discounted_price").setScale(2, RoundingMode.HALF_UP);
                r.discountEndsAt = rs.getObject("discount_ends_at", LocalDate.class);
            }
            r.periodType = PeriodType.valueOf(rs.getString("period_type"));
            r.startDate = rs.getObject("start_date", LocalDate.class);
            r.endDate = rs.getObject("end_date", LocalDate.class);
            int cap = rs.getInt("capacity");
            r.capacity = rs.wasNull() ? null : cap;
            r.accepting = rs.getBoolean("accepting_applications");
            String lv = rs.getString("level");
            r.level = lv == null ? null : CourseLevel.valueOf(lv);
            r.tryout = rs.getBoolean("tryout_required");
            r.freeTrial = rs.getBoolean("free_trial");
            r.para = rs.getBoolean("is_para");
            r.approach = CourseDisabilityApproach.valueOf(rs.getString("disability_approach"));
            r.healthWarning = rs.getBoolean("health_warning");
            r.wheelchair = rs.getBoolean("wheelchair");
            OffsetDateTime published = rs.getObject("published_at", OffsetDateTime.class);
            r.publishedAt = published == null ? null : published.toInstant();
            r.thumbKey = rs.getString("thumb_key");
            r.provider = new CourseCardResponse.ProviderRef(rs.getObject("provider_id", UUID.class), rs.getString("provider_name"),
                    ProviderType.valueOf(rs.getString("provider_type")));
            return r;
        }

        private static Short shortOrNull(ResultSet rs, String col) throws SQLException {
            short v = rs.getShort(col);
            return rs.wasNull() ? null : v;
        }

        CourseCardResponse toCard(List<NamedRefResponse> subBranches, List<ScheduleSlotResponse> schedule, String thumbnailUrl) {
            return new CourseCardResponse(id, name, type, lessonFormat, provider, branch, customBranchName, subBranches,
                    locationMode, locationMode == LocationMode.ONLINE, cityName, districtName, neighborhoodName, exactVenue, distanceKm,
                    ageMin, ageMax, gradeMin, gradeMax, allGradeLevels, gender, schedule, sessions, hours, free, priceAmount,
                    currency, billingPeriod, monthly, discountActive, discountType, discountValue, discountedPrice, discountEndsAt, periodType, startDate, endDate, capacity, accepting, level,
                    new CourseCardResponse.Badges(tryout, freeTrial, para, approach != CourseDisabilityApproach.STANDARD, approach,
                            wheelchair, healthWarning),
                    publishedAt, thumbnailUrl);
        }
    }

}
