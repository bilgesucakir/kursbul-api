package com.kursbul.api.service.admin.impl;

import com.kursbul.api.dto.admin.AdminPromoteBranchRequest;
import com.kursbul.api.dto.admin.AdminPromoteBranchResponse;
import com.kursbul.api.entity.reference.BranchCategoryEntity;
import com.kursbul.api.entity.reference.BranchEntity;
import com.kursbul.api.entity.reference.SubBranchEntity;
import com.kursbul.api.entity.reference.enums.CourseType;
import com.kursbul.api.exception.ApiException;
import com.kursbul.api.repository.reference.BranchCategoryRepository;
import com.kursbul.api.repository.reference.BranchRepository;
import com.kursbul.api.repository.reference.SubBranchRepository;
import com.kursbul.api.service.admin.AdminBranchService;
import com.kursbul.api.service.admin.support.AdminAudit;
import com.kursbul.api.service.reference.ReferenceDataService;
import com.kursbul.api.util.Text;
import com.kursbul.api.util.activitylog.ActivityActions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * "Add a Diğer name to the fixed list" (doc 23 section 11). Plain SQL with bound parameters for the checks and the move; the grouping of
 * custom names is the one of {@code GET /admin/custom-branches}: {@code fold_tr(trim(custom_branch_name))} per type.
 */
@Service
public class AdminBranchServiceImpl implements AdminBranchService {

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");
    private static final String MATCH = "type = :type and custom_branch_name is not null and fold_tr(trim(custom_branch_name)) = :folded";

    private final NamedParameterJdbcTemplate jdbc;
    private final BranchRepository branches;
    private final SubBranchRepository subBranches;
    private final BranchCategoryRepository categories;
    private final ReferenceDataService reference;
    private final AdminAudit audit;

    public AdminBranchServiceImpl(NamedParameterJdbcTemplate jdbc, BranchRepository branches, SubBranchRepository subBranches,
                                  BranchCategoryRepository categories, ReferenceDataService reference, AdminAudit audit) {
        this.jdbc = jdbc;
        this.branches = branches;
        this.subBranches = subBranches;
        this.categories = categories;
        this.reference = reference;
        this.audit = audit;
    }

    @Override
    @Transactional
    public AdminPromoteBranchResponse promote(AdminPromoteBranchRequest req) {
        CourseType type = req.type();
        MapSqlParameterSource match = new MapSqlParameterSource().addValue("type", type.name()).addValue("folded", Text.fold(req.name().trim()));
        Long matching = jdbc.queryForObject("select count(*) from course where " + MATCH, match, Long.class);
        if (matching == null || matching == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "CUSTOM_BRANCH_NOT_FOUND", "No course of this type has this custom branch name.");
        }
        String note = AdminAudit.note(req.note());
        Integer branchId;
        Integer subBranchId = null;
        boolean mapped = req.targetBranchId() != null;
        long moved;
        if (mapped) {
            if (req.categoryId() != null || req.parentBranchId() != null || req.nameTr() != null || req.nameEn() != null || req.slug() != null) {
                throw bad("VALIDATION_FAILED", "With targetBranchId nothing is created: leave categoryId, parentBranchId, nameTr, nameEn and slug out.");
            }
            branchId = activeBranch(req.targetBranchId(), type).getId();
            moved = moveToBranch(match, branchId);
        } else {
            String nameTr = Text.trimToNull(req.nameTr());
            String nameEn = Text.trimToNull(req.nameEn());
            if (nameTr == null || nameEn == null) {
                throw bad("VALIDATION_FAILED", "nameTr and nameEn are required.");
            }
            BranchEntity parent = null;
            BranchCategoryEntity category = null;
            if (req.parentBranchId() != null) {
                parent = activeBranch(req.parentBranchId(), type);
            } else {
                if (req.categoryId() == null) {
                    throw bad("VALIDATION_FAILED", "categoryId is required to create a branch.");
                }
                category = categories.findById(req.categoryId())
                        .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BRANCH_CATEGORY_NOT_FOUND", "Category not found."));
                if (category.getType() != type) {
                    throw bad("CATEGORY_TYPE_MISMATCH", "The category belongs to another course type.");
                }
            }
            String slug = slug(req.slug(), nameTr);
            assertNameFree(type, List.of(Text.fold(nameTr), Text.fold(req.name().trim())));
            try {
                if (parent == null) {
                    if (count("select count(*) from branch where slug = :slug", new MapSqlParameterSource("slug", slug)) > 0) {
                        throw slugExists();
                    }
                    BranchEntity b = new BranchEntity();
                    b.setCategory(category);
                    b.setSlug(slug);
                    b.setNameTr(nameTr);
                    b.setNameEn(nameEn);
                    b.setFeatured(false);
                    b.setActive(true);
                    branchId = branches.saveAndFlush(b).getId();
                    moved = moveToBranch(match, branchId);
                } else {
                    if (count("select count(*) from sub_branch where branch_id = :b and slug = :slug",
                            new MapSqlParameterSource("b", parent.getId()).addValue("slug", slug)) > 0) {
                        throw slugExists();
                    }
                    SubBranchEntity s = new SubBranchEntity();
                    s.setBranch(parent);
                    s.setSlug(slug);
                    s.setNameTr(nameTr);
                    s.setNameEn(nameEn);
                    s.setActive(true);
                    subBranchId = subBranches.saveAndFlush(s).getId();
                    branchId = parent.getId();
                    moved = moveToSubBranch(match, branchId, subBranchId);
                }
            } catch (DataIntegrityViolationException e) {
                throw slugExists(); // a concurrent insert took the slug
            }
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("type", type.name());
        details.put("branchId", branchId);
        if (subBranchId != null) {
            details.put("subBranchId", subBranchId);
        }
        details.put("mapped", mapped);
        details.put("movedCourses", moved);
        if (note != null) {
            details.put("note", note);
        }
        audit.record(ActivityActions.ADMIN_BRANCH_ADDED, subBranchId == null ? ActivityActions.TARGET_BRANCH : ActivityActions.TARGET_SUB_BRANCH,
                null, null, null, details);
        evictAfterCommit();
        return new AdminPromoteBranchResponse(branchId, subBranchId, moved);
    }

    // ---------------------------------------------------------------- moves

    private long moveToBranch(MapSqlParameterSource match, int branchId) {
        return jdbc.update("update course set branch_id = :b, custom_branch_name = null, version = version + 1, updated_at = now() where " + MATCH,
                new MapSqlParameterSource(match.getValues()).addValue("b", branchId));
    }

    private long moveToSubBranch(MapSqlParameterSource match, int branchId, int subBranchId) {
        MapSqlParameterSource p = new MapSqlParameterSource(match.getValues()).addValue("s", subBranchId);
        jdbc.update("insert into course_sub_branch (course_id, sub_branch_id) select id, :s from course where " + MATCH
                + " on conflict do nothing", p);
        return jdbc.update("update course set branch_id = :b, custom_branch_name = null, version = version + 1, updated_at = now() where " + MATCH,
                p.addValue("b", branchId));
    }

    // ---------------------------------------------------------------- checks

    private BranchEntity activeBranch(int id, CourseType type) {
        BranchEntity b = branches.findWithCategoryById(id).filter(x -> Boolean.TRUE.equals(x.getActive()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "BRANCH_NOT_FOUND", "Branch not found."));
        if (b.getCategory().getType() != type) {
            throw bad("BRANCH_TYPE_MISMATCH", "The branch belongs to another course type.");
        }
        return b;
    }

    /** 409 BRANCH_EXISTS when an active branch or sub-branch of the type already has one of the folded names; the answer holds its id. */
    private void assertNameFree(CourseType type, List<String> foldedNames) {
        MapSqlParameterSource p = new MapSqlParameterSource("type", type.name()).addValue("names", foldedNames);
        List<Map<String, Object>> hit = jdbc.queryForList("select b.id, 'BRANCH' kind from branch b join branch_category c on c.id = b.category_id "
                + "where c.type = :type and b.active and fold_tr(b.name_tr) in (:names) union all "
                + "select s.id, 'SUB_BRANCH' from sub_branch s join branch b on b.id = s.branch_id join branch_category c on c.id = b.category_id "
                + "where c.type = :type and b.active and s.active and fold_tr(s.name_tr) in (:names) limit 1", p);
        if (!hit.isEmpty()) {
            Map<String, Object> row = hit.get(0);
            throw ApiException.withDetails(HttpStatus.CONFLICT, "BRANCH_EXISTS",
                    "An active " + row.get("kind") + " with this name already exists (id " + row.get("id") + "). Map the courses onto it instead.",
                    Map.of("existingId", row.get("id"), "existingKind", row.get("kind")));
        }
    }

    private static String slug(String given, String nameTr) {
        String s = Text.trimToNull(given);
        if (s != null) {
            if (!SLUG.matcher(s).matches()) {
                throw bad("INVALID_SLUG", "The slug holds lowercase letters a-z, digits and single hyphens only.");
            }
            return s;
        }
        String derived = Text.fold(nameTr).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (derived.length() > 100) {
            derived = derived.substring(0, 100).replaceAll("-+$", "");
        }
        if (derived.isEmpty()) {
            throw bad("INVALID_SLUG", "A slug cannot be made from this name: give one.");
        }
        return derived;
    }

    private static ApiException slugExists() {
        return new ApiException(HttpStatus.CONFLICT, "BRANCH_SLUG_EXISTS", "This slug is already used.");
    }

    private static ApiException bad(String code, String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, message);
    }

    private long count(String sql, MapSqlParameterSource p) {
        Long n = jdbc.queryForObject(sql, p, Long.class);
        return n == null ? 0 : n;
    }

    /** The public reference lists are cached in memory (doc 14): forget them once the new branch is committed. */
    private void evictAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    reference.evictBranches();
                }
            });
        } else {
            reference.evictBranches();
        }
    }
}
