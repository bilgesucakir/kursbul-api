package com.kursbul.api.service.stats.impl;

import com.kursbul.api.dto.stats.PeriodResponse;
import com.kursbul.api.dto.stats.PrivateCount;
import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.dto.stats.StatsPeriod;
import com.kursbul.api.dto.stats.WhoAppliesResponse;
import com.kursbul.api.dto.stats.WhoAppliesResponse.Distribution;
import com.kursbul.api.dto.stats.WhoAppliesResponse.GenderSplit;
import com.kursbul.api.dto.stats.WhoAppliesResponse.SupportNeeds;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.service.stats.WhoAppliesStatsService;
import com.kursbul.api.service.stats.support.StatsCourses;
import com.kursbul.api.service.stats.support.StatsCourses.Course;
import com.kursbul.api.service.stats.support.StatsEntitlements;
import com.kursbul.api.service.stats.support.StatsEntitlements.StatsFeature;
import com.kursbul.api.util.stats.AgeBands;
import com.kursbul.api.util.stats.StatsPrivacy;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who applies (doc 10 sections 1 and 3, doc 22): age bands for the courses that are not Eğitim, grades for Eğitim, the
 * gender split for sports and the number of applicants with support needs. Aggregate only: the rows are read, counted in
 * memory and dropped; no name, id or birth date leaves this class. The minimum group size is applied by
 * {@link StatsPrivacy}.
 */
@Service
public class WhoAppliesStatsServiceImpl implements WhoAppliesStatsService {

    private static final int MAX_GRADE = 13;

    private final NamedParameterJdbcTemplate jdbc;
    private final StatsCourses courses;
    private final StatsEntitlements entitlements;
    private final Clock clock;

    public WhoAppliesStatsServiceImpl(NamedParameterJdbcTemplate jdbc, StatsCourses courses, StatsEntitlements entitlements, Clock clock) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.entitlements = entitlements;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public WhoAppliesResponse whoApplies(UUID providerId, LocalDate from, LocalDate to, StatsFilter filter) {
        entitlements.requireStats(providerId, StatsFeature.WHO_APPLIES);
        StatsPeriod period = StatsPeriod.resolve(from, to, clock);
        List<Course> list = courses.load(providerId, filter);
        boolean anyOther = list.stream().anyMatch(c -> c.type() != CourseType.EDUCATION);
        boolean anyEducation = list.stream().anyMatch(c -> c.type() == CourseType.EDUCATION);
        boolean anySports = list.stream().anyMatch(c -> c.type() == CourseType.SPORTS);

        long[] ages = new long[6];
        long[] grades = new long[MAX_GRADE + 1];
        long[] gender = new long[2]; // male, female (sports)
        long[] other = new long[3];  // applicants, with support needs, education without a grade
        if (!list.isEmpty()) {
            MapSqlParameterSource p = new MapSqlParameterSource("ids", StatsCourses.ids(list)).addValue("from", period.startAt())
                    .addValue("to", period.endAt());
            // Only the columns that are counted. No name, no id, no birth date leaves the database: the age is computed here.
            jdbc.query("select c.type, a.applicant_gender, a.applicant_grade, "
                    + "cast(extract(year from age(cast(a.submitted_at at time zone 'Europe/Istanbul' as date), a.applicant_birth_date)) as integer) as age, "
                    + "coalesce(h.has_support_needs, false) as support "
                    + "from application a join course c on c.id = a.course_id left join application_health h on h.application_id = a.id "
                    + "where a.course_id in (:ids) and a.submitted_at >= :from and a.submitted_at < :to", p, rs -> {
                CourseType type = CourseType.valueOf(rs.getString("type"));
                other[0]++;
                if (rs.getBoolean("support")) {
                    other[1]++;
                }
                if (type == CourseType.EDUCATION) {
                    int grade = rs.getInt("applicant_grade");
                    if (!rs.wasNull() && grade >= 1 && grade <= MAX_GRADE) {
                        grades[grade]++;
                    } else {
                        other[2]++;
                    }
                } else {
                    ages[AgeBands.index(AgeBands.of(Math.max(0, rs.getInt("age"))))]++;
                }
                if (type == CourseType.SPORTS) {
                    gender["MALE".equals(rs.getString("applicant_gender")) ? 0 : 1]++;
                }
            });
        }

        Distribution age = anyOther ? new Distribution(StatsPrivacy.single(sum(ages)), StatsPrivacy.mergeSmall(AgeBands.ordered(ages))) : null;
        Distribution grade = anyEducation ? new Distribution(StatsPrivacy.single(sum(grades)), StatsPrivacy.mergeSmall(gradeBands(grades))) : null;
        GenderSplit split = null;
        if (anySports) {
            List<PrivateCount> g = StatsPrivacy.suppressCategories(gender[0], gender[1]);
            split = new GenderSplit(StatsPrivacy.single(gender[0] + gender[1]), g.get(0), g.get(1));
        }
        SupportNeeds support = new SupportNeeds(StatsPrivacy.single(other[0]), StatsPrivacy.single(other[1]));
        return new WhoAppliesResponse(PeriodResponse.of(period), age, grade, split, support);
    }

    private static List<StatsPrivacy.Band> gradeBands(long[] grades) {
        List<StatsPrivacy.Band> bands = new ArrayList<>();
        for (int g = 1; g <= MAX_GRADE; g++) {
            bands.add(new StatsPrivacy.Band(g, g, grades[g]));
        }
        return bands;
    }

    private static long sum(long[] values) {
        long total = 0;
        for (long v : values) {
            total += v;
        }
        return total;
    }
}
