package com.kursbul.api.dto.reference;

import java.util.List;

/** A branch with its sub-branches and search aliases (detail shape). */
public record BranchDetailResponse(Integer id, String slug, Integer categoryId, String type, String nameTr, String nameEn,
                                   boolean featured, List<SubBranchResponse> subBranches, List<String> aliases) {
}
