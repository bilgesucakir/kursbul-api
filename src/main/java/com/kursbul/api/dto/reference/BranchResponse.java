package com.kursbul.api.dto.reference;

import java.util.List;

/** A branch with its sub-branches (list shape). */
public record BranchResponse(Integer id, String slug, Integer categoryId, String type, String nameTr, String nameEn,
                             boolean featured, List<SubBranchResponse> subBranches) {
}
