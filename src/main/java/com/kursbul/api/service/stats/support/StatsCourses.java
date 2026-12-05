package com.kursbul.api.service.stats.support;

import com.kursbul.api.dto.stats.StatsFilter;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.course.enums.LessonFormat;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * The courses a stats request is about: the provider's own PUBLISHED and ARCHIVED courses (a draft was never visible, so it
 * has no numbers), narrowed by the filters. The provider id of the path is part of every query, so another provider's
 * courses can never be in the list; a foreign {@code courseId} filter is a 404 {@code COURSE_NOT_FOUND}.
 */
@Component
public class StatsCourses {

    /** The columns the stats need of one course. */
    public record Course(UUID id, String name, CourseType type, LessonFormat lessonFormat, CourseStatus status, Integer capacity, boolean tryoutRequired) {

        public boolean sportsTryout() {
            return type == CourseType.SPORTS && tryoutRequired;
        }
    }

    private final NamedParameterJdbcTemplate jdbc;

    StatsCourses(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<Course> load(UUID providerId, StatsFilter f) {
        MapSqlParameterSource p = new MapSqlParameterSource("provider", providerId);
        StringBuilder where = new StringBuilder("c.provider_id = :provider and c.status in ('PUBLISHED', 'ARCHIVED')");
        if (f.courseId() != null) {
            Integer own = jdbc.queryForObject("select count(*) from course where id = :id and provider_id = :provider",
                    new MapSqlParameterSource("id", f.courseId()).addValue("provider", providerId), Integer.class);
            if (own == null || own == 0) {
                throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
            }
            where.append(" and c.id = :courseId");
            p.addValue("courseId", f.courseId());
        }
        if (f.type() != null) {
            where.append(" and c.type = :type");
            p.addValue("type", f.type().name());
        }
        if (f.lessonFormat() != null) {
            where.append(" and c.lesson_format = :format");
            p.addValue("format", f.lessonFormat().name());
        }
        return jdbc.query("select c.id, c.name, c.type, c.lesson_format, c.status, c.capacity, c.tryout_required from course c where " + where
                + " order by c.name, c.id", p, (rs, i) -> new Course(rs.getObject("id", UUID.class), rs.getString("name"),
                CourseType.valueOf(rs.getString("type")), LessonFormat.valueOf(rs.getString("lesson_format")),
                CourseStatus.valueOf(rs.getString("status")), (Integer) rs.getObject("capacity"), rs.getBoolean("tryout_required")));
    }

    public static List<UUID> ids(List<Course> courses) {
        return courses.stream().map(Course::id).toList();
    }
}
