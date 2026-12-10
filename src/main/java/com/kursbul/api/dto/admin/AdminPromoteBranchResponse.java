package com.kursbul.api.dto.admin;

/**
 * Result of promoting a "Diğer" name. {@code branchId} is the new branch, the existing target branch, or the parent of the new
 * sub-branch; {@code subBranchId} is set only when a sub-branch was created.
 */
public record AdminPromoteBranchResponse(Integer branchId, Integer subBranchId, long movedCourses) {
}
