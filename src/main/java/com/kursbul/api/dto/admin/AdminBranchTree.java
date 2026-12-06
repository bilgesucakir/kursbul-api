package com.kursbul.api.dto.admin;

import com.kursbul.api.entity.reference.enums.CourseType;
import java.util.List;

/**
 * The whole branch list for the admin (admin panel 3.9): every course type with its categories, branches and sub-branches,
 * inactive ones included, each with how many courses use it. {@code courseCount} counts courses of every status,
 * {@code publishedCount} only the published ones.
 *
 * @param uncategorized branches without a category (none in the seed; listed so nothing is hidden)
 */
public record AdminBranchTree(List<TypeNode> types, List<BranchNode> uncategorized) {

    public record TypeNode(CourseType type, long courseCount, long publishedCount, List<CategoryNode> categories) {
    }

    public record CategoryNode(int id, String slug, String nameTr, String nameEn, boolean active, long courseCount, long publishedCount,
                               List<BranchNode> branches) {
    }

    public record BranchNode(int id, String slug, String nameTr, String nameEn, boolean active, long courseCount, long publishedCount,
                             List<SubBranchNode> subBranches) {
    }

    public record SubBranchNode(int id, String slug, String nameTr, String nameEn, boolean active, long courseCount, long publishedCount) {
    }
}
