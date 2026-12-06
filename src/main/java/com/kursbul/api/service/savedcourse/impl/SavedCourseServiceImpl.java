package com.kursbul.api.service.savedcourse.impl;

import com.kursbul.api.config.RateLimitProperties;
import com.kursbul.api.config.SavedCoursesProperties;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseIdsResponse;
import com.kursbul.api.dto.savedcourse.SavedCourseResponse;
import com.kursbul.api.dto.search.CourseCardResponse;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.security.ratelimit.RateLimiter;
import com.kursbul.api.service.savedcourse.SavedCourseService;
import com.kursbul.api.service.search.support.CourseCardQueries;
import com.kursbul.api.service.search.support.PublicVisibilityChecker;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.search.PublicVisibility;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Saved courses (doc 17). A course that is not public is never returned (list, ids): the row stays and shows up again when the course is public again. One row per (account, course) in {@code saved_course}. Visibility is always decided by
 * {@link PublicVisibility} (through {@link PublicVisibilityChecker} when saving and inside the list SQL), so the list can never
 * show more than the public search would. The cards of the list come from {@link CourseCardQueries}, the same query as the public
 * search. No query here returns another account's rows: every one is bound to the account id of the path.
 */
@Service
public class SavedCourseServiceImpl implements SavedCourseService {

    private final NamedParameterJdbcTemplate jdbc;
    private final CourseCardQueries cards;
    private final PublicVisibilityChecker visibility;
    private final PublicVisibilitySql publicSql;
    private final RateLimiter rateLimiter;
    private final RateLimitProperties rateLimits;
    private final SavedCoursesProperties settings;
    private final Clock clock;

    public SavedCourseServiceImpl(NamedParameterJdbcTemplate jdbc, CourseCardQueries cards, PublicVisibilityChecker visibility,
                                  RateLimiter rateLimiter, RateLimitProperties rateLimits, SavedCoursesProperties settings, Clock clock, PublicVisibilitySql publicSql) {
        this.publicSql = publicSql;
        this.jdbc = jdbc;
        this.cards = cards;
        this.visibility = visibility;
        this.rateLimiter = rateLimiter;
        this.rateLimits = rateLimits;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void save(UUID accountId, UUID courseId) {
        limit(accountId);
        if (!visibility.courseIsPublic(courseId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found.");
        }
        MapSqlParameterSource p = new MapSqlParameterSource("account", accountId).addValue("course", courseId);
        // The limit counts every row of the account, hidden courses included, so hidden saves cannot grow without bound.
        // One save at a time per account, so two parallel requests cannot both pass the limit check.
        jdbc.queryForList("select id from account where id = :account for update", p);
        Integer already = jdbc.queryForObject("select count(*) from saved_course where account_id = :account and course_id = :course", p, Integer.class);
        if (already != null && already > 0) {
            return;
        }
        Integer total = jdbc.queryForObject("select count(*) from saved_course where account_id = :account", p, Integer.class);
        if (total != null && total >= settings.max()) {
            throw new ApiException(HttpStatus.CONFLICT, "SAVED_COURSES_LIMIT", "You can save at most " + settings.max() + " courses. Remove one first.");
        }
        p.addValue("at", OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        jdbc.update("insert into saved_course (account_id, course_id, saved_at) values (:account, :course, :at) "
                + "on conflict (account_id, course_id) do nothing", p);
    }

    @Override
    @Transactional
    public void unsave(UUID accountId, UUID courseId) {
        limit(accountId);
        jdbc.update("delete from saved_course where account_id = :account and course_id = :course",
                new MapSqlParameterSource("account", accountId).addValue("course", courseId));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<SavedCourseResponse> list(UUID accountId, int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource("account", accountId).addValue("limit", size).addValue("offset", (long) page * size);
        String visible = " from saved_course sc join course c on c.id = sc.course_id join provider p on p.id = c.provider_id "
                + "where sc.account_id = :account and " + publicSql.coursePublic();
        Long total = jdbc.queryForObject("select count(*)" + visible, p, Long.class);
        long count = total == null ? 0 : total;

        record Row(UUID courseId, Instant savedAt) {
        }
        List<Row> rows = jdbc.query("select sc.course_id, sc.saved_at" + visible + " order by sc.saved_at desc, sc.course_id limit :limit offset :offset", p,
                (rs, i) -> new Row(rs.getObject("course_id", UUID.class), rs.getObject("saved_at", OffsetDateTime.class).toInstant()));

        // The cards come from the same query as the public search (it adds the visibility rules itself).
        Map<UUID, CourseCardResponse> byId = new HashMap<>();
        if (!rows.isEmpty()) {
            List<UUID> pageIds = rows.stream().map(Row::courseId).toList();
            for (CourseCardResponse card : cards.fetch(" and c.id in (:ids)", "0", false, "c.id", new MapSqlParameterSource("ids", pageIds), pageIds.size(), 0)) {
                byId.put(card.id(), card);
            }
        }
        List<SavedCourseResponse> items = new ArrayList<>(rows.size());
        for (Row r : rows) {
            CourseCardResponse card = byId.get(r.courseId());
            if (card != null) { // a course hidden between the two queries is simply left out
                items.add(new SavedCourseResponse(r.savedAt(), card));
            }
        }
        int totalPages = (int) ((count + size - 1) / size);
        return new PageResponse<>(items, page, size, count, totalPages);
    }

    @Override
    @Transactional(readOnly = true)
    public SavedCourseIdsResponse ids(UUID accountId) {
        List<UUID> ids = jdbc.queryForList("select sc.course_id from saved_course sc join course c on c.id = sc.course_id "
                + "join provider p on p.id = c.provider_id where sc.account_id = :account and " + publicSql.coursePublic()
                + " order by sc.saved_at desc, sc.course_id", new MapSqlParameterSource("account", accountId), UUID.class);
        return new SavedCourseIdsResponse(ids);
    }

    private void limit(UUID accountId) {
        rateLimiter.check("saved-courses-account", accountId.toString(), rateLimits.savedCoursesPerAccountPerMinute(), Duration.ofMinutes(1));
    }
}
