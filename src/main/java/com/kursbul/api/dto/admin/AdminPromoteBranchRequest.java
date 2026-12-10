package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.reference.enums.CourseType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Turn a "Diğer" name into part of the fixed list (doc 23 section 11).
 *
 * @param type           the course type of the name, as in {@code GET /admin/custom-branches}
 * @param name           the custom name as that list shows it (matched ignoring case, spaces at the ends and Turkish letters)
 * @param categoryId     category of the new branch (must be of {@code type}); needed when creating a branch
 * @param parentBranchId when set, a sub-branch is created under this branch (of {@code type}) instead of a branch
 * @param targetBranchId when set, nothing is created: the courses move onto this existing active branch of {@code type}
 *                       (then categoryId, parentBranchId, nameTr, nameEn and slug must be absent)
 * @param nameTr         Turkish name of the new branch or sub-branch (required when creating)
 * @param nameEn         English name (required when creating)
 * @param slug           optional; derived from nameTr when absent
 * @param note           optional, at most 500 characters, no personal data (activity log)
 */
public record AdminPromoteBranchRequest(
        @NotNull CourseType type,
        @NotBlank @Size(max = 80) String name,
        Integer categoryId,
        Integer parentBranchId,
        Integer targetBranchId,
        @Size(max = 100) String nameTr,
        @Size(max = 100) String nameEn,
        @Size(max = 100) String slug,
        @Size(max = 500) String note) {
}
