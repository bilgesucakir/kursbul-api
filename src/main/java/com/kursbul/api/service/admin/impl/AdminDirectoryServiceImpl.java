package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.admin.AdminAccountItem;
import com.kursbul.api.dto.admin.AdminApplicationDetail;
import com.kursbul.api.dto.admin.AdminApplicationItem;
import com.kursbul.api.dto.admin.AdminBranchTree;
import com.kursbul.api.dto.admin.AdminCustomBranch;
import com.kursbul.api.dto.admin.AdminOverview;
import com.kursbul.api.dto.application.ApplicationResponse;
import com.kursbul.api.dto.common.PageResponse;
import com.kursbul.api.entity.account.enums.AccountStatus;
import com.kursbul.api.entity.account.enums.AccountType;
import com.kursbul.api.entity.application.ApplicationEntity;
import com.kursbul.api.entity.application.enums.ApplicationStatus;
import com.kursbul.api.entity.course.CourseEntity;
import com.kursbul.api.entity.course.enums.CourseStatus;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.mapper.application.ApplicationMapper;
import com.kursbul.api.repository.application.ApplicationRepository;
import com.kursbul.api.service.admin.AdminDirectoryService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.util.StatsDays;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The admin panel's lists and counts (doc 23 section 7). Plain SQL with bound parameters only; the WHERE clauses are built from fixed
 * pieces, never from input. Lists of people never hold an email, a phone, a birth date or health data.
 */
@Service
public class AdminDirectoryServiceImpl implements AdminDirectoryService {

    private final NamedParameterJdbcTemplate jdbc;
    private final ApplicationRepository applications;
    private final ApplicationMapper applicationMapper;
    private final AdminAudit audit;
    private final Clock clock;

    public AdminDirectoryServiceImpl(NamedParameterJdbcTemplate jdbc, ApplicationRepository applications, ApplicationMapper applicationMapper,
                                     AdminAudit audit, Clock clock) {
        this.jdbc = jdbc;
        this.applications = applications;
        this.applicationMapper = applicationMapper;
        this.audit = audit;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- overview

    @Override
    @Transactional(readOnly = true)
    public AdminOverview overview() {
        MapSqlParameterSource none = new MapSqlParameterSource();
        Map<String, Long> byType = zeros(AccountType.values());
        groupCounts("select account_type k, count(*) n from account group by account_type", none, byType);
        Map<String, Long> byStatus = zeros(AccountStatus.values());
        groupCounts("select status k, count(*) n from account group by status", none, byStatus);
        Map<String, Long> providers = jdbc.queryForObject("""
                select count(*) filter (where p.active) active, count(*) filter (where not p.active) inactive,
                       count(*) filter (where p.active and not exists (
                           select 1 from provider_member m join account a on a.id = m.account_id
                           where m.provider_id = p.id and a.status = 'ACTIVE')) no_active_manager
                from provider p
                """, none, (rs, i) -> {
            Map<String, Long> m = new LinkedHashMap<>();
            m.put("active", rs.getLong("active"));
            m.put("inactive", rs.getLong("inactive"));
            m.put("noActiveManager", rs.getLong("no_active_manager"));
            return m;
        });
        Map<String, Long> courses = zeros(CourseStatus.values());
        groupCounts("select status k, count(*) n from course group by status", none, courses);
        long onHold = count("select count(*) from course where admin_hold_at is not null", none);
        long recent = count("select count(*) from application where submitted_at >= :since",
                new MapSqlParameterSource("since", Timestamp.from(clock.instant().minus(Duration.ofDays(30)))));
        long openReports = count("select count(*) from report where status = 'OPEN'", none);
        return new AdminOverview(byType, byStatus, providers, courses, onHold, recent, openReports);
    }

    // ---------------------------------------------------------------- accounts (A1)

    @Override
    @Transactional
    public PageResponse<AdminAccountItem> accounts(AccountType type, AccountStatus status, String q, int page, int size) {
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (type != null) {
            where.add("account_type = :type");
            p.addValue("type", type.name());
        }
        if (status != null) {
            where.add("status = :status");
            p.addValue("status", status.name());
        }
        String name = Text.trimToNull(q);
        if (name != null) {
            // Turkish folding on both sides (fold_tr, V11, and its twin Text.fold), as in the public search: "isik", "IŞIK" and "Işık"
            // all find "Işık". Plain lower() / ilike would follow the database locale and miss the dotted / dotless i pairs.
            where.add("fold_tr(first_name || ' ' || last_name) like :q escape '\\'");
            p.addValue("q", "%" + Text.escapeLike(Text.fold(name)) + "%");
        }
        String filter = where.isEmpty() ? "" : " where " + String.join(" and ", where);
        long total = count("select count(*) from account" + filter, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminAccountItem> items = jdbc.query("select id, account_type, status, first_name, last_name, email_verified_at, created_at from account"
                + filter + " order by created_at desc, id desc limit :limit offset :offset", p, (rs, i) -> new AdminAccountItem(
                rs.getObject("id", UUID.class), AccountType.valueOf(rs.getString("account_type")), AccountStatus.valueOf(rs.getString("status")),
                rs.getString("first_name"), rs.getString("last_name"), rs.getTimestamp("email_verified_at") != null,
                rs.getTimestamp("created_at").toInstant()));
        // A1: every page view is logged. The name search itself is free text about a person, so only whether there was one is kept.
        audit.record(ActivityActions.ADMIN_ACCOUNTS_LISTED, ActivityActions.TARGET_ACCOUNT, null, null, null,
                AdminAudit.details(null, "page", page, "type", type == null ? null : type.name(), "status", status == null ? null : status.name(),
                        "nameSearch", name != null, "results", items.size()));
        return page(items, page, size, total);
    }

    // ---------------------------------------------------------------- applications (3.6, A6)

    @Override
    @Transactional
    public PageResponse<AdminApplicationItem> applications(ApplicationStatus status, UUID courseId, UUID providerId, CourseType type, LocalDate from,
                                                           LocalDate to, int page, int size) {
        if (from != null && to != null && to.isBefore(from)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_PERIOD", "The start date is after the end date.");
        }
        List<String> where = new ArrayList<>();
        MapSqlParameterSource p = new MapSqlParameterSource();
        if (status != null) {
            where.add("a.status = :status");
            p.addValue("status", status.name());
        }
        if (courseId != null) {
            where.add("a.course_id = :courseId");
            p.addValue("courseId", courseId);
        }
        if (providerId != null) {
            where.add("c.provider_id = :providerId");
            p.addValue("providerId", providerId);
        }
        if (type != null) {
            where.add("c.type = :type");
            p.addValue("type", type.name());
        }
        if (from != null) {
            where.add("a.submitted_at >= :from");
            p.addValue("from", Timestamp.from(StatsDays.startOf(from).toInstant()));
        }
        if (to != null) {
            where.add("a.submitted_at < :to");
            p.addValue("to", Timestamp.from(StatsDays.startOf(to.plusDays(1)).toInstant()));
        }
        String filter = " from application a left join course c on c.id = a.course_id" + (where.isEmpty() ? "" : " where " + String.join(" and ", where));
        long total = count("select count(*)" + filter, p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminApplicationItem> items = jdbc.query("select a.id, a.status, c.id course_id, c.type, a.course_name_snapshot, c.provider_id, "
                + "a.provider_name_snapshot, a.account_id, a.applicant_first_name, a.applicant_last_name, a.submitted_at, a.updated_at"
                + filter + " order by a.submitted_at desc, a.id desc limit :limit offset :offset", p, (rs, i) -> new AdminApplicationItem(
                rs.getObject("id", UUID.class), ApplicationStatus.valueOf(rs.getString("status")), rs.getObject("course_id", UUID.class),
                rs.getString("type") == null ? null : CourseType.valueOf(rs.getString("type")), rs.getString("course_name_snapshot"),
                rs.getObject("provider_id", UUID.class), rs.getString("provider_name_snapshot"), rs.getObject("account_id", UUID.class),
                rs.getString("applicant_first_name"), rs.getString("applicant_last_name"), rs.getTimestamp("submitted_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant()));
        audit.record(ActivityActions.ADMIN_APPLICATIONS_LISTED, ActivityActions.TARGET_APPLICATION, null, null, null,
                AdminAudit.details(null, "page", page, "status", status == null ? null : status.name(), "courseId", courseId, "providerId", providerId,
                        "results", items.size()));
        return page(items, page, size, total);
    }

    /** Built from the entity, never through {@link ApplicationMapper#detail}: that one reads the health row, this view must not. */
    @Override
    @Transactional
    public AdminApplicationDetail application(UUID applicationId) {
        ApplicationEntity a = applications.findById(applicationId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "APPLICATION_NOT_FOUND", "Application not found."));
        CourseEntity c = a.getCourse();
        UUID accountId = a.getAccount().getId();
        // Not scoped to the provider: the team does not see the admin's reading. The subject makes it go with the person's account.
        audit.record(ActivityActions.ADMIN_APPLICATION_VIEWED, ActivityActions.TARGET_APPLICATION, applicationId, null, accountId, null);
        ApplicationResponse.Guardian guardian = a.getGuardianFirstName() == null ? null
                : new ApplicationResponse.Guardian(a.getGuardianFirstName(), a.getGuardianLastName(), a.getGuardianPhone(), a.getGuardianRelationship());
        ApplicationResponse.Tryout tryout = a.getTryoutAt() == null ? null : new ApplicationResponse.Tryout(a.getTryoutAt(), a.getTryoutPlace(), a.getTryoutNotes());
        return new AdminApplicationDetail(a.getId(), a.getStatus(), c == null ? null : c.getId(), c == null ? null : c.getType(),
                a.getCourseNameSnapshot(), c == null ? null : c.getProvider().getId(), a.getProviderNameSnapshot(), accountId,
                new ApplicationResponse.Applicant(a.getApplicantFirstName(), a.getApplicantLastName(), a.getApplicantBirthDate(),
                        ApplicationMapper.ageOn(a.getApplicantBirthDate(), applicationMapper.today()), a.getApplicantGender(), a.getApplicantPhone(),
                        a.getApplicantGrade()),
                a.getRelationship(), guardian, a.getNotes(), a.getHealthWarningsAcknowledgedAt() != null, tryout, a.getRejectionReason(),
                a.getRejectionNote(), a.getRemovalReasonNote(), a.getSubmittedAt(), a.getUpdatedAt(), a.getFirstResponseAt(), a.getAcceptedAt(),
                a.getFinalStatusAt());
    }

    // ---------------------------------------------------------------- branches (3.9)

    private record Counts(long all, long published) {
        static final Counts NONE = new Counts(0, 0);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminBranchTree branches() {
        MapSqlParameterSource none = new MapSqlParameterSource();
        Map<Integer, Counts> perBranch = counts("select branch_id k, count(*) n, count(*) filter (where status = 'PUBLISHED') pub "
                + "from course where branch_id is not null group by branch_id");
        Map<Integer, Counts> perSub = counts("select s.sub_branch_id k, count(*) n, count(*) filter (where c.status = 'PUBLISHED') pub "
                + "from course_sub_branch s join course c on c.id = s.course_id group by s.sub_branch_id");
        Map<String, Counts> perType = new HashMap<>();
        jdbc.query("select type, count(*) n, count(*) filter (where status = 'PUBLISHED') pub from course group by type", none,
                rs -> {
                    perType.put(rs.getString("type"), new Counts(rs.getLong("n"), rs.getLong("pub")));
                });

        Map<Integer, List<AdminBranchTree.SubBranchNode>> subsOf = new HashMap<>();
        jdbc.query("select id, branch_id, slug, name_tr, name_en, active from sub_branch order by name_tr, id", none, rs -> {
            int id = rs.getInt("id");
            Counts n = perSub.getOrDefault(id, Counts.NONE);
            subsOf.computeIfAbsent(rs.getInt("branch_id"), k -> new ArrayList<>()).add(new AdminBranchTree.SubBranchNode(id, rs.getString("slug"),
                    rs.getString("name_tr"), rs.getString("name_en"), rs.getBoolean("active"), n.all(), n.published()));
        });
        Map<Integer, List<AdminBranchTree.BranchNode>> branchesOf = new HashMap<>();
        List<AdminBranchTree.BranchNode> uncategorized = new ArrayList<>();
        jdbc.query("select id, category_id, slug, name_tr, name_en, active from branch order by name_tr, id", none, rs -> {
            int id = rs.getInt("id");
            Counts n = perBranch.getOrDefault(id, Counts.NONE);
            AdminBranchTree.BranchNode node = new AdminBranchTree.BranchNode(id, rs.getString("slug"), rs.getString("name_tr"), rs.getString("name_en"),
                    rs.getBoolean("active"), n.all(), n.published(), subsOf.getOrDefault(id, List.of()));
            int category = rs.getInt("category_id");
            if (rs.wasNull()) {
                uncategorized.add(node);
            } else {
                branchesOf.computeIfAbsent(category, k -> new ArrayList<>()).add(node);
            }
        });
        Map<String, List<AdminBranchTree.CategoryNode>> categoriesOf = new HashMap<>();
        jdbc.query("select id, type, slug, name_tr, name_en, active from branch_category order by sort_order, id", none, rs -> {
            int id = rs.getInt("id");
            List<AdminBranchTree.BranchNode> branches = branchesOf.getOrDefault(id, List.of());
            // A course has one branch, so the sum over the branches is the category's count.
            long all = branches.stream().mapToLong(AdminBranchTree.BranchNode::courseCount).sum();
            long published = branches.stream().mapToLong(AdminBranchTree.BranchNode::publishedCount).sum();
            categoriesOf.computeIfAbsent(rs.getString("type"), k -> new ArrayList<>()).add(new AdminBranchTree.CategoryNode(id, rs.getString("slug"),
                    rs.getString("name_tr"), rs.getString("name_en"), rs.getBoolean("active"), all, published, branches));
        });
        List<AdminBranchTree.TypeNode> types = new ArrayList<>();
        for (CourseType t : CourseType.values()) {
            Counts n = perType.getOrDefault(t.name(), Counts.NONE);
            types.add(new AdminBranchTree.TypeNode(t, n.all(), n.published(), categoriesOf.getOrDefault(t.name(), List.of())));
        }
        return new AdminBranchTree(types, uncategorized);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AdminCustomBranch> customBranches(CourseType type, int page, int size) {
        MapSqlParameterSource p = new MapSqlParameterSource();
        String filter = " from course where custom_branch_name is not null and trim(custom_branch_name) <> ''";
        if (type != null) {
            filter += " and type = :type";
            p.addValue("type", type.name());
        }
        // fold_tr (V11): "Zıpzıp", "ZIPZIP" and "zipzip" are one name, whatever the database locale.
        String grouped = filter + " group by fold_tr(trim(custom_branch_name)), type";
        long total = count("select count(*) from (select 1" + grouped + ") g", p);
        p.addValue("limit", size).addValue("offset", (long) page * size);
        List<AdminCustomBranch> items = jdbc.query("select min(trim(custom_branch_name)) name, type, count(*) n, "
                + "count(*) filter (where status = 'PUBLISHED') pub" + grouped + " order by n desc, name, type limit :limit offset :offset", p,
                (rs, i) -> new AdminCustomBranch(rs.getString("name"), CourseType.valueOf(rs.getString("type")), rs.getLong("n"), rs.getLong("pub")));
        return page(items, page, size, total);
    }

    // ---------------------------------------------------------------- helpers

    private static <E extends Enum<E>> Map<String, Long> zeros(E[] values) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (E v : values) {
            m.put(v.name(), 0L);
        }
        return m;
    }

    private void groupCounts(String sql, MapSqlParameterSource p, Map<String, Long> into) {
        jdbc.query(sql, p, rs -> {
            into.put(rs.getString("k"), rs.getLong("n"));
        });
    }

    private Map<Integer, Counts> counts(String sql) {
        Map<Integer, Counts> m = new HashMap<>();
        jdbc.query(sql, new MapSqlParameterSource(), rs -> {
            m.put(rs.getInt("k"), new Counts(rs.getLong("n"), rs.getLong("pub")));
        });
        return m;
    }

    private long count(String sql, MapSqlParameterSource p) {
        Long n = jdbc.queryForObject(sql, p, Long.class);
        return n == null ? 0 : n;
    }

    private static <T> PageResponse<T> page(List<T> items, int page, int size, long total) {
        return new PageResponse<>(items, page, size, total, (int) ((total + size - 1) / size));
    }
}
