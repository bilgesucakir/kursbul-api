package com.kursbul.api.service.admin;

import com.kursbul.api.dto.admin.AdminPromoteBranchRequest;
import com.kursbul.api.dto.admin.AdminPromoteBranchResponse;

/** Grows the fixed branch list from the "Diğer" names providers typed (doc 23 section 11). */
public interface AdminBranchService {

    /**
     * Creates a branch (or a sub-branch under {@code parentBranchId}), or maps onto {@code targetBranchId}, and moves every course of that
     * type whose custom branch name matches onto it. One transaction; logged {@code ADMIN_BRANCH_ADDED}; the reference cache is evicted
     * after the commit. 404 CUSTOM_BRANCH_NOT_FOUND, BRANCH_CATEGORY_NOT_FOUND, BRANCH_NOT_FOUND; 400 CATEGORY_TYPE_MISMATCH,
     * BRANCH_TYPE_MISMATCH, INVALID_SLUG, VALIDATION_FAILED; 409 BRANCH_SLUG_EXISTS, BRANCH_EXISTS.
     */
    AdminPromoteBranchResponse promote(AdminPromoteBranchRequest request);
}
