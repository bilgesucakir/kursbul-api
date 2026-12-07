package com.kursbul.api.service.admin.impl;

import com.kursbul.api.config.MembershipProperties;
import com.kursbul.api.dto.admin.AdminCourseDetail;
import com.kursbul.api.dto.admin.AdminCourseItem;
import com.kursbul.api.dto.admin.AdminImageItem;
import com.kursbul.api.dto.admin.AdminMembershipItem;
import com.kursbul.api.dto.admin.AdminProviderItem;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.image.enums.ImageKind;
import com.kursbul.api.entity.membership.enums.MembershipSource;
import com.kursbul.api.entity.membership.enums.MembershipState;
import com.kursbul.api.entity.provider.enums.ProviderType;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.course.CourseRepository;
import com.kursbul.api.service.admin.AdminCatalogService;
import com.kursbul.api.service.course.CourseService;
import com.kursbul.api.service.image.support.ImageViews;
import com.kursbul.api.service.search.support.PublicVisibilitySql;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.search.PublicVenuePhotos;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Plain SQL with bound parameters only; the WHERE clauses are built from fixed pieces, never from input (like {@code AdminDirectoryServiceImpl}).
 * "Visible" always comes from {@link PublicVisibilitySql}, the same fragments as the public search.
 */
@Service
public class AdminCatalogServiceImpl implements AdminCatalogService {

    private final NamedParameterJdbcTemplate jdbc;
    private final PublicVisibilitySql publicSql;
    private final ImageViews imageViews;
    private final CourseRepository courseRows;
    private final CourseService courses;
    private final MembershipProperties membership;

    public AdminCatalogServiceImpl(NamedParameterJdbcTemplate jdbc, PublicVisibilitySql publicSql, ImageViews imageViews, CourseRepository courseRows,
                                   CourseService courses, MembershipProperties membership) {
        this.jdbc = jdbc;
        this.publicSql = publicSql;
        this.imageViews = imageViews;
        this.courseRows = courseRows;
        this.courses = courses;
        this.membership = membership;
    }

    // ---------------------------------------------------------------- providers

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminProviderItem> providers(String q, Boolean active, Boolean visible, ProviderType type, int page, int size) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        String name = Text.trimToNull(q);
        if (name != null) {
            where.add("fold_tr(p.name) like :q escape '\\'");
            p.addValue("q", "%" + Text.escapeLike(Text.fold(name)) + "%");
        }
        if (active != null) {
            where.add(active ? "p.active" : "not p.active");
        }
        String vis = "(" + publicSql.providerActive() + ")";
        if (visible != null) {
            where.add(visible ? vis : "not " + vis);
        }
        if (type != null) {
            where.add("p.provider_type = :type");
            p.addValue("type", type.name());
        }
        String from = " from provider p join plan pl on pl.id = p.plan_id left join location l on l.provider_id = p.id and l.is_primary "
                + "left join district d on d.id = l.district_id left join city c on c.id = d.city_id" + whereOf(where);
        long total = count("select count(*)" + from, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminProviderItem> items = jdbc.query("select p.id, p.name, p.provider_type, c.name city, p.active, " + vis + " visible, pl.code plan_code, "
                + "(select count(*) from course co where co.provider_id = p.id) courses, p.created_at" + from
                + " order by p.created_at desc, p.id desc limit :limit offset :offset", p, (rs, i) -> new AdminProviderItem(
                rs.getObject("id", UUID.class), rs.getString("name"), ProviderType.valueOf(rs.getString("provider_type")), rs.getString("city"),
                rs.getBoolean("active"), rs.getBoolean("visible"), rs.getString("plan_code"), rs.getLong("courses"), instant(rs, "created_at")));
        return page(items, page, size, total);
    }

    // ---------------------------------------------------------------- courses

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminCourseItem> courses(String q, CourseStatus status, CourseType type, UUID providerId, Boolean onHold, int page, int size) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        String name = Text.trimToNull(q);
        if (name != null) {
            where.add("fold_tr(c.name) like :q escape '\\'");
            p.addValue("q", "%" + Text.escapeLike(Text.fold(name)) + "%");
        }
        if (status != null) {
            where.add("c.status = :status");
            p.addValue("status", status.name());
        }
        if (type != null) {
            where.add("c.type = :type");
            p.addValue("type", type.name());
        }
        if (providerId != null) {
            where.add("c.provider_id = :providerId");
            p.addValue("providerId", providerId);
        }
        if (onHold != null) {
            where.add(onHold ? "c.admin_hold_at is not null" : "c.admin_hold_at is null");
        }
        String from = " from course c join provider p on p.id = c.provider_id" + whereOf(where);
        long total = count("select count(*)" + from, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminCourseItem> items = jdbc.query("select c.id, c.name, c.provider_id, p.name provider_name, c.type, c.status, c.admin_hold_at, "
                + "c.accepting_applications, (" + publicSql.coursePublic() + ") visible, c.updated_at" + from
                + " order by c.updated_at desc, c.id desc limit :limit offset :offset", p, (rs, i) -> new AdminCourseItem(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getObject("provider_id", UUID.class), rs.getString("provider_name"),
                CourseType.valueOf(rs.getString("type")), CourseStatus.valueOf(rs.getString("status")), rs.getTimestamp("admin_hold_at") != null,
                rs.getBoolean("accepting_applications"), rs.getBoolean("visible"), instant(rs, "updated_at")));
        return page(items, page, size, total);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminCourseDetail course(UUID courseId) {
        CourseEntity row = courseRows.findById(courseId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "Course not found."));
        UUID providerId = row.getProvider().getId();
        MapSqlParameterSource p = new MapSqlParameterSource("id", courseId);
        Map<ApplicationStatus, Long> byStatus = new EnumMap<>(ApplicationStatus.class);
        for (ApplicationStatus s : ApplicationStatus.values()) {
            byStatus.put(s, 0L);
        }
        jdbc.query("select status, count(*) n from application where course_id = :id group by status", p,
                rs -> {
                    byStatus.put(ApplicationStatus.valueOf(rs.getString("status")), rs.getLong("n"));
                });
        long total = byStatus.values().stream().mapToLong(Long::longValue).sum();
        long saved = count("select count(*) from saved_course where course_id = :id", p);
        long conversations = count("select count(*) from conversation where course_id = :id", p);
        boolean visible = count("select count(*) from course c join provider p on p.id = c.provider_id where c.id = :id and " + publicSql.coursePublic(), p) > 0;
        return new AdminCourseDetail(courses.get(providerId, courseId), providerId, row.getProvider().getName(),
                !Boolean.FALSE.equals(row.getProvider().getActive()), visible, new AdminCourseDetail.Counts(byStatus, total, saved, conversations));
    }

    // ---------------------------------------------------------------- images

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminImageItem> images(ImageKind kind, UUID providerId, int page, int size) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (kind != null) {
            where.add("i.kind = :kind");
            p.addValue("kind", kind.name());
        }
        if (providerId != null) {
            where.add("i.provider_id = :providerId");
            p.addValue("providerId", providerId);
        }
        // The same rule as PublicVisibilityChecker.imageIsPublic: the provider is public and the picture's parent shows it.
        String visible = "(" + publicSql.providerActive() + " and (i.kind in ('PROVIDER_LOGO', 'PROVIDER_COVER') or (i.kind = 'COURSE_PHOTO' and c.status = 'PUBLISHED') "
                + "or (i.kind = 'LOCATION_PHOTO' and " + PublicVenuePhotos.VISIBLE + ")))";
        String from = " from image i join provider p on p.id = i.provider_id left join course c on c.id = i.course_id "
                + "left join location l on l.id = i.location_id" + whereOf(where);
        long total = count("select count(*)" + from, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminImageItem> items = jdbc.query("select i.id, i.kind, i.provider_id, p.name provider_name, i.course_id, i.location_id, i.width, i.height, "
                + "i.base_key, i.content_type, " + visible + " visible, i.created_at" + from + " order by i.created_at desc, i.id desc limit :limit offset :offset",
                p, (rs, n) -> {
                    ImageKind k = ImageKind.valueOf(rs.getString("kind"));
                    UUID id = rs.getObject("id", UUID.class);
                    return new AdminImageItem(id, k, rs.getObject("provider_id", UUID.class), rs.getString("provider_name"),
                            rs.getObject("course_id", UUID.class), rs.getObject("location_id", UUID.class),
                            imageViews.response(id, k, rs.getInt("width"), rs.getInt("height"), rs.getString("base_key"), rs.getString("content_type")),
                            rs.getBoolean("visible"), instant(rs, "created_at"));
                });
        return page(items, page, size, total);
    }

    // ---------------------------------------------------------------- memberships

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminMembershipItem> memberships(MembershipState state, String plan, MembershipSource source, int page, int size) {
        // Same rules as MembershipResolver (doc 27): a running ACTIVE / GRACE row wins, else the free period (created_at + period), else NONE
        // (with the newest bought membership shown for its end date and source). The period text comes from Period.toString(), never from input.
        String freeEnds = "((p.created_at at time zone 'UTC' + interval '" + membership.freePeriod() + "') at time zone 'UTC')";
        String current = "(m.status = 'ACTIVE' and m.expires_at > now()) or (m.status = 'GRACE' and m.grace_expires_at > now())";
        String stateSql = "case when m.id is not null and (" + current + ") then m.status when " + freeEnds + " > now() then 'FREE_PERIOD' else 'NONE' end";
        String planSql = "case when m.id is not null and (" + current + ") then pl.code when " + freeEnds + " > now() then 'FREE_PERIOD' else null end";
        String from = " from provider p left join lateral (select pm.* from provider_membership pm where pm.provider_id = p.id order by "
                + "case when (pm.status = 'ACTIVE' and pm.expires_at > now()) or (pm.status = 'GRACE' and pm.grace_expires_at > now()) then 0 else 1 end, "
                + "pm.expires_at desc limit 1) m on true left join plan pl on pl.id = m.plan_id";
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (state != null) {
            where.add("(" + stateSql + ") = :state");
            p.addValue("state", state.name());
        }
        if (plan != null) {
            where.add("(" + planSql + ") = :plan");
            p.addValue("plan", plan);
        }
        if (source != null) {
            where.add("m.source = :source");
            p.addValue("source", source.name());
        }
        String filter = from + whereOf(where);
        long total = count("select count(*)" + filter, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminMembershipItem> items = jdbc.query("select p.id, p.name, " + stateSql + " state, " + planSql + " plan_code, m.source, "
                + "case when m.id is not null and (" + current + ") then (case when m.status = 'GRACE' then m.grace_expires_at else m.expires_at end) "
                + "when " + freeEnds + " > now() then " + freeEnds + " else m.expires_at end expires, m.auto_renew, m.id mid" + filter
                + " order by p.created_at desc, p.id desc limit :limit offset :offset", p, (rs, i) -> {
                    boolean bought = rs.getObject("mid") != null;
                    String src = rs.getString("source");
                    return new AdminMembershipItem(rs.getObject("id", UUID.class), rs.getString("name"), MembershipState.valueOf(rs.getString("state")),
                            rs.getString("plan_code"), src == null ? null : MembershipSource.valueOf(src), instant(rs, "expires"),
                            bought && !"FREE_PERIOD".equals(rs.getString("state")) ? rs.getBoolean("auto_renew") : null);
                });
        return page(items, page, size, total);
    }

    // ---------------------------------------------------------------- helpers

    private static String whereOf(List<String> where) {
        return where.isEmpty() ? "" : " where " + String.join(" and ", where);
    }

    private long count(String sql, MapSqlParameterSource p) {
        Long n = jdbc.queryForObject(sql, p, Long.class);
        return n == null ? 0 : n;
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static <T> PageResponse<T> page(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }
}
